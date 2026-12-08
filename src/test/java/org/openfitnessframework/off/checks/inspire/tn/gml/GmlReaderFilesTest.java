package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-1 to AC-4 and EC-1, EC-3 to EC-6: files, order and outcomes. */
class GmlReaderFilesTest {

  @TempDir Path dir;

  @Test
  void readsExactlyTheListedFilesInCodePointOrder() throws Exception {
    List<Path> opened = new ArrayList<>();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) -> {
              opened.add(file.getFileName());
              return files.open(file);
            });
    Path root = Fixtures.dir("road-network");
    Streamed result =
        Streamed.read(reader, SnapshotFiles.of(root, List.of("roads.gml", "nodes.gml")));
    assertThat(result.files())
        .containsExactly(
            new FileResult("nodes.gml", FileOutcome.READ),
            new FileResult("roads.gml", FileOutcome.READ));
    // two passes (PROJ-14): each listed file once per pass, in the same order
    assertThat(opened)
        .containsExactly(
            Path.of("nodes.gml"), Path.of("roads.gml"), Path.of("nodes.gml"), Path.of("roads.gml"));
    assertThat(result.objectsById("Unlisted_1")).isEmpty();
    assertThat(result.problems()).isEmpty();
  }

  @Test
  void ordersByCodePointsNotByUtf16Units() {
    // U+FF21 sorts before U+1F600 by code points, after it by UTF-16 units
    String supplementary = "😀.gml";
    String bmp = "Ａ.gml";
    SnapshotFiles files =
        Snapshots.in(dir)
            .file(supplementary, "<a/>")
            .file(bmp, "<a/>")
            .file("b/a.gml", "<a/>")
            .file("a.gml", "<a/>")
            .directory(List.of(supplementary, bmp, "b/a.gml", "a.gml", "a.gml"));
    assertThat(files.paths()).containsExactly("a.gml", "b/a.gml", bmp, supplementary);
    assertThat(files.isSingleFile()).isFalse();
  }

  @Test
  void aSingleFileSnapshotReadsExactlyThatFile() {
    SnapshotFiles files =
        Snapshots.in(dir)
            .file(
                "roads.gml", Snapshots.collection("<wfs:member><tn:A gml:id=\"a\"/></wfs:member>"))
            .file(
                "other.gml", Snapshots.collection("<wfs:member><tn:A gml:id=\"b\"/></wfs:member>"))
            .single("roads.gml");
    Streamed result = Snapshots.read(files);
    assertThat(files.isSingleFile()).isTrue();
    assertThat(result.files()).containsExactly(new FileResult("roads.gml", FileOutcome.READ));
    assertThat(result.objects()).extracting(GmlObject::gmlId).containsExactly("a");
  }

  @Test
  void readsAnyNameAsXml() throws Exception {
    Path root = Fixtures.dir("broken");
    Streamed result =
        Streamed.read(
            GmlReader.create(), SnapshotFiles.of(root, List.of("not-xml.txt", "empty.gml")));
    assertThat(result.files())
        .containsExactly(
            new FileResult("empty.gml", FileOutcome.NOT_READ),
            new FileResult("not-xml.txt", FileOutcome.NOT_READ));
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::file, ReadingProblem::line)
        .containsExactly(
            tuple(ProblemCode.XML_NOT_WELL_FORMED, "empty.gml", 1),
            tuple(ProblemCode.XML_NOT_WELL_FORMED, "not-xml.txt", 1));
  }

  @Test
  void aZipArchiveIsNotWellFormed() throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("roads.gml"));
      zip.write(Snapshots.collection("").getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    Streamed result =
        Snapshots.read(Snapshots.in(dir).file("data.zip", bytes.toByteArray()).directory());
    assertThat(result.files()).containsExactly(new FileResult("data.zip", FileOutcome.NOT_READ));
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.XML_NOT_WELL_FORMED);
  }

  @Test
  void problemsAreOrderedByFileLineColumnAndCode() {
    String twoProblems =
        Snapshots.collection(
            "<wfs:member><tn:A gml:id=\"1a\"/></wfs:member>\n"
                + "<wfs:member><tn:A gml:id=\"x\"/></wfs:member><wfs:member><tn:A gml:id=\"x\"/>"
                + "</wfs:member>");
    Streamed result =
        Snapshots.read(
            Snapshots.in(dir)
                .file("b.gml", twoProblems)
                .file("a.gml", "<a><b></a>")
                .file("c.xml", "<plain/>")
                .directory(List.of("c.xml", "b.gml", "a.gml", "missing.gml")));
    assertThat(result.problems())
        .extracting(
            ReadingProblem::file,
            ReadingProblem::code,
            ReadingProblem::line,
            ReadingProblem::column)
        .containsExactly(
            tuple("a.gml", ProblemCode.XML_NOT_WELL_FORMED, 1, 9),
            tuple("b.gml", ProblemCode.INVALID_GML_ID, 1, 273),
            tuple("b.gml", ProblemCode.DUPLICATE_GML_ID, 2, 56),
            tuple("c.xml", ProblemCode.NOT_GML_32, 0, 0),
            tuple("missing.gml", ProblemCode.FILE_UNREADABLE, 0, 0));
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(
            FileOutcome.INCOMPLETE, FileOutcome.READ, FileOutcome.NOT_GML_32, FileOutcome.NOT_READ);
    assertThat(result.problemCount(ProblemCode.INVALID_GML_ID)).isEqualTo(1);
    assertThat(result.problemCount(ProblemCode.ENCODING_ERROR)).isZero();
  }

  @Test
  void aMissingOrUnopenableFileIsUnreadable() throws IOException {
    Files.createDirectories(dir.resolve("adir"));
    Streamed result =
        Snapshots.read(SnapshotFiles.of(dir, List.of("missing.gml", "adir", "", "/abs.gml")));
    assertThat(result.files()).extracting(FileResult::outcome).containsOnly(FileOutcome.NOT_READ);
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsOnly(ProblemCode.FILE_UNREADABLE);
    assertThat(result.problems()).allMatch(p -> !p.hasLocation());

    Streamed single = Snapshots.read(SnapshotFiles.of(dir.resolve("gone.gml"), List.of()));
    assertThat(single.files()).containsExactly(new FileResult("gone.gml", FileOutcome.NOT_READ));
  }

  @Test
  void anOpenFailureIsUnreadable() throws Exception {
    Snapshots.in(dir).file("a.gml", "<a/>").directory();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) -> {
              throw new IOException("denied");
            });
    Streamed result = Streamed.read(reader, SnapshotFiles.of(dir, List.of("a.gml")));
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.FILE_UNREADABLE);
  }

  @Test
  void anIoErrorInTheMiddleOfAFileMakesItIncomplete() throws Exception {
    String content =
        Snapshots.collection(
            "<wfs:member><tn:A gml:id=\"a\"/></wfs:member>" + "<!-- padding -->".repeat(5000));
    Snapshots.in(dir).file("a.gml", content).directory();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) ->
                new FilterInputStream(Files.newInputStream(file)) {
                  private int read;

                  @Override
                  public int read(byte[] b, int off, int len) throws IOException {
                    if (read > 40_000) {
                      throw new IOException("disk gone");
                    }
                    int n = super.read(b, off, Math.min(len, 1000));
                    read += Math.max(n, 0);
                    return n;
                  }
                });
    Streamed result = Streamed.read(reader, SnapshotFiles.of(dir, List.of("a.gml")));
    assertThat(result.files()).containsExactly(new FileResult("a.gml", FileOutcome.INCOMPLETE));
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::hasLocation)
        .containsExactly(tuple(ProblemCode.FILE_UNREADABLE, true));
    assertThat(result.objects()).singleElement().matches(GmlObject::fromIncompleteFile);
  }

  @Test
  void aFailureToCloseAFileKeepsItsOutcome() throws Exception {
    Snapshots.in(dir).file("a.xml", "<plain/>").directory();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) ->
                new FilterInputStream(Files.newInputStream(file)) {
                  @Override
                  public void close() throws IOException {
                    super.close();
                    throw new IOException("close failed");
                  }
                });
    Streamed result = Streamed.read(reader, SnapshotFiles.of(dir, List.of("a.xml")));
    assertThat(result.files()).containsExactly(new FileResult("a.xml", FileOutcome.NOT_GML_32));
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.NOT_GML_32);
  }

  @Test
  void anIoErrorAtTheStartMakesItNotRead() throws Exception {
    Snapshots.in(dir).file("a.gml", "<a/>").directory();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) ->
                new InputStream() {
                  @Override
                  public int read() throws IOException {
                    throw new IOException("disk gone");
                  }

                  @Override
                  public int read(byte[] b, int off, int len) throws IOException {
                    throw new IOException("disk gone");
                  }
                });
    Streamed result = Streamed.read(reader, SnapshotFiles.of(dir, List.of("a.gml")));
    assertThat(result.files()).containsExactly(new FileResult("a.gml", FileOutcome.NOT_READ));
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.FILE_UNREADABLE);
  }

  @Test
  void symbolicLinksAndPathsOutsideTheRootAreNotFollowed() throws IOException {
    Path outside = Files.createDirectories(dir.resolve("outside"));
    Files.writeString(
        outside.resolve("secret.gml"),
        "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\" gml:id=\"secret\"/>");
    Path root = Files.createDirectories(dir.resolve("root"));
    Files.createSymbolicLink(root.resolve("link.gml"), outside.resolve("secret.gml"));
    Files.createSymbolicLink(root.resolve("linkdir"), outside);
    Files.writeString(
        root.resolve("ok.gml"), "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\" gml:id=\"ok\"/>");
    Streamed result =
        Snapshots.read(
            SnapshotFiles.of(
                root,
                List.of(
                    "link.gml",
                    "linkdir/secret.gml",
                    "../outside/secret.gml",
                    "sub/../../outside/secret.gml",
                    "./ok.gml",
                    "x/../ok.gml")));
    assertThat(result.files())
        .extracting(FileResult::path, FileResult::outcome)
        .containsExactly(
            tuple("../outside/secret.gml", FileOutcome.NOT_READ),
            tuple("./ok.gml", FileOutcome.READ),
            tuple("link.gml", FileOutcome.NOT_READ),
            tuple("linkdir/secret.gml", FileOutcome.NOT_READ),
            tuple("sub/../../outside/secret.gml", FileOutcome.NOT_READ),
            tuple("x/../ok.gml", FileOutcome.READ));
    assertThat(result.objectsById("secret")).isEmpty();
  }

  @Test
  void gml311IsNotGml32AndMixedFilesKeepOnlyGml32Ids() throws Exception {
    Path root = Fixtures.dir("broken");
    Streamed result =
        Streamed.read(
            GmlReader.create(),
            SnapshotFiles.of(root, List.of("gml-3.1.1.gml", "mixed-namespaces.gml")));
    assertThat(result.files())
        .containsExactly(
            new FileResult("gml-3.1.1.gml", FileOutcome.NOT_GML_32),
            new FileResult("mixed-namespaces.gml", FileOutcome.READ));
    assertThat(result.objects()).extracting(GmlObject::gmlId).containsExactly("RoadNode_1");
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::file)
        .containsExactly(tuple(ProblemCode.NOT_GML_32, "gml-3.1.1.gml"));
  }

  @Test
  void aFileWithoutGml32DeliversNothing() {
    Streamed result =
        Snapshots.readOne(
            dir,
            "<a xmlns:xlink=\"http://www.w3.org/1999/xlink\""
                + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">"
                + "<b xlink:href=\"#x\"/><c xsi:nil=\"true\"/><d nilReason=\"unknown\"/></a>");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_GML_32);
    assertThat(result.references()).isEmpty();
    assertThat(result.voidProperties()).isEmpty();
  }

  @Test
  void referencesBeforeTheFirstGmlAreKeptOnceGmlAppears() {
    Streamed result =
        Snapshots.readOne(
            dir,
            "<a xmlns:xlink=\"http://www.w3.org/1999/xlink\""
                + " xmlns:gml=\"http://www.opengis.net/gml/3.2\">"
                + "<b xlink:href=\"#x\"/><c nilReason=\"unknown\"/><gml:name>n</gml:name></a>");
    assertThat(result.files()).extracting(FileResult::outcome).containsExactly(FileOutcome.READ);
    assertThat(result.references()).extracting(Reference::value).containsExactly("#x");
    assertThat(result.voidProperties())
        .extracting(VoidProperty::nilReason)
        .containsExactly("unknown");
  }

  @Test
  void anIncompleteFileWithoutGmlKeepsWhatWasFound() {
    Streamed result =
        Snapshots.readOne(
            dir, "<a xmlns:xlink=\"http://www.w3.org/1999/xlink\"><b xlink:href=\"#x\"/><c>");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.INCOMPLETE);
    assertThat(result.references()).singleElement().matches(Reference::fromIncompleteFile);
  }

  @Test
  void malformedContentAfterTheLastObjectKeepsAndMarksTheObjects() throws Exception {
    Path root = Fixtures.dir("broken");
    Streamed result =
        Streamed.read(
            GmlReader.create(), SnapshotFiles.of(root, List.of("malformed-after-last-object.gml")));
    assertThat(result.files())
        .containsExactly(new FileResult("malformed-after-last-object.gml", FileOutcome.INCOMPLETE));
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::line)
        .containsExactly(tuple(ProblemCode.XML_NOT_WELL_FORMED, 13));
    assertThat(result.objects())
        .extracting(GmlObject::gmlId, GmlObject::fromIncompleteFile)
        .containsExactly(tuple("RoadNode_1", true), tuple("RoadNode_2", true));
    assertThat(result.references()).singleElement().matches(Reference::fromIncompleteFile);
  }

  @Test
  void trailingContentAfterTheRootIsIncomplete() {
    Streamed result =
        Snapshots.readOne(
            dir, "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\" gml:id=\"a\"/><b/>");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.INCOMPLETE);
    assertThat(result.objects()).singleElement().matches(GmlObject::fromIncompleteFile);
  }

  @Test
  void anUnboundPrefixIsNotWellFormed() {
    Streamed result = Snapshots.readOne(dir, "<x:a/>");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_READ);
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.XML_NOT_WELL_FORMED);
  }
}
