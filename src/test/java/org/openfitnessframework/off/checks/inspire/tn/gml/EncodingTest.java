package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** AC-7 and EC-2: encodings. */
class EncodingTest {

  @TempDir Path dir;

  private static GmlSnapshot fixture(String name) throws InterruptedException {
    return GmlReader.create().read(SnapshotFiles.of(Fixtures.dir("encodings"), List.of(name)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "utf-8-bom.gml",
        "utf-8-no-declaration.gml",
        "utf-16le-bom.gml",
        "utf-16be-bom.gml",
        "iso-8859-1.gml"
      })
  void readsEachEncodingLikeItsUtf8Equivalent(String name) throws Exception {
    GmlSnapshot utf8 = fixture("utf-8.gml");
    GmlSnapshot other = fixture(name);
    assertThat(other.files()).extracting(FileResult::outcome).containsExactly(FileOutcome.READ);
    assertThat(other.problems()).isEmpty();
    int shift = name.contains("no-declaration") ? -1 : 0;
    assertThat(other.objects())
        .extracting(o -> o.gmlId(), o -> o.line() - shift, o -> o.column(), o -> o.member())
        .containsExactlyElementsOf(
            utf8.objects().stream()
                .map(o -> tuple(o.gmlId(), o.line(), o.column(), o.member()))
                .toList());
    assertThat(other.objects())
        .extracting(GmlObject::gmlId)
        .containsExactly("Knoten_Straße_1", "Knoten_Café_2");
    assertThat(other.objectsByIdentifier("cs", "Straße 1")).hasSize(1);
  }

  @Test
  void aByteOrderMarkThatContradictsTheDeclarationIsAnEncodingError() throws Exception {
    GmlSnapshot result = fixture("bom-contradiction.gml");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_READ);
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::line, ReadingProblem::column)
        .containsExactly(tuple(ProblemCode.ENCODING_ERROR, 1, 1));
  }

  @Test
  void anUnsupportedEncodingIsAnEncodingError() throws Exception {
    GmlSnapshot result = fixture("unsupported-encoding.gml");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_READ);
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::line, ReadingProblem::column)
        .containsExactly(tuple(ProblemCode.ENCODING_ERROR, 1, 1));
  }

  @Test
  void undecodableBytesStopAtTheirPosition() throws Exception {
    GmlSnapshot result = fixture("invalid-utf-8.gml");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.INCOMPLETE);
    String line5 =
        Files.readAllLines(Fixtures.dir("encodings").resolve("utf-8.gml"), StandardCharsets.UTF_8)
            .get(4);
    int column = line5.indexOf(">Straße 1") + 1 + ">Stra".length();
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::line, ReadingProblem::column)
        .containsExactly(tuple(ProblemCode.ENCODING_ERROR, 5, column));
    assertThat(result.objects())
        .extracting(GmlObject::gmlId, GmlObject::fromIncompleteFile)
        .containsExactly(tuple("Knoten_Straße_1", true));
  }

  private static final String DOC =
      "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\"><b gml:id=\"b\"/></a>";

  private GmlSnapshot read(byte[] bytes) {
    return Snapshots.read(Snapshots.in(dir).file("data.gml", bytes).single("data.gml"));
  }

  private static byte[] concat(byte[] a, byte[] b) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.writeBytes(a);
    out.writeBytes(b);
    return out.toByteArray();
  }

  private static byte[] bytes(int... values) {
    byte[] b = new byte[values.length];
    for (int i = 0; i < values.length; i++) {
      b[i] = (byte) values[i];
    }
    return b;
  }

  private void assertRead(byte[] bytes) {
    GmlSnapshot result = read(bytes);
    assertThat(result.problems()).isEmpty();
    assertThat(result.objects()).extracting(GmlObject::gmlId).containsExactly("b");
  }

  private void assertEncodingError(byte[] bytes, int line, int column) {
    GmlSnapshot result = read(bytes);
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::line, ReadingProblem::column)
        .containsExactly(tuple(ProblemCode.ENCODING_ERROR, line, column));
  }

  @Test
  void detectsWideEncodingsWithAndWithoutByteOrderMark() {
    Charset utf32be = Charset.forName("UTF-32BE");
    Charset utf32le = Charset.forName("UTF-32LE");
    String declared16 = "<?xml version=\"1.0\" encoding=\"UTF-16\"?>" + DOC;
    // XML 1.0 appendix F: UTF-16 needs a byte order mark or a declaration
    assertThat(read(DOC.getBytes(StandardCharsets.UTF_16LE)).problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.XML_NOT_WELL_FORMED);
    assertRead(declared16.getBytes(StandardCharsets.UTF_16LE));
    assertRead(declared16.getBytes(StandardCharsets.UTF_16BE));
    assertRead(
        concat(
            bytes(0xFF, 0xFE),
            "<?xml version='1.0' encoding='UTF-16LE'?>"
                .concat(DOC)
                .getBytes(StandardCharsets.UTF_16LE)));
    assertRead(concat(bytes(0x00, 0x00, 0xFE, 0xFF), DOC.getBytes(utf32be)));
    assertRead(concat(bytes(0xFF, 0xFE, 0x00, 0x00), DOC.getBytes(utf32le)));
    assertRead(
        concat(
            bytes(0xFF, 0xFE, 0x00, 0x00),
            "<?xml version='1.0' encoding='UTF-32'?>".concat(DOC).getBytes(utf32le)));
    assertRead(DOC.getBytes(utf32be));
    assertRead(DOC.getBytes(utf32le));
    assertRead(("<?xml version='1.0' encoding='UTF-32'?>" + DOC).getBytes(utf32le));
  }

  @Test
  void refusesContradictionsBetweenBytesAndDeclaration() {
    byte[] leBom = bytes(0xFF, 0xFE);
    assertEncodingError(
        concat(
            leBom,
            "<?xml version='1.0' encoding='UTF-8'?>"
                .concat(DOC)
                .getBytes(StandardCharsets.UTF_16LE)),
        1,
        1);
    assertEncodingError(
        concat(
            leBom,
            "<?xml version='1.0' encoding='UTF-16BE'?>"
                .concat(DOC)
                .getBytes(StandardCharsets.UTF_16LE)),
        1,
        1);
    assertEncodingError(
        ("<?xml version='1.0' encoding='UTF-16'?>" + DOC).getBytes(StandardCharsets.US_ASCII),
        1,
        1);
    assertEncodingError(
        ("<?xml version='1.0' encoding='UTF-8'?>" + DOC).getBytes(StandardCharsets.UTF_16BE), 1, 1);
    assertEncodingError(
        concat(
            bytes(0x00, 0x00, 0xFE, 0xFF),
            "<?xml version='1.0' encoding='UTF-16'?>"
                .concat(DOC)
                .getBytes(Charset.forName("UTF-32BE"))),
        1,
        1);
    assertEncodingError(
        ("<?xml version='1.0' encoding='not a charset!'?>" + DOC).getBytes(StandardCharsets.UTF_8),
        1,
        1);
    assertEncodingError(
        ("<?xml version='1.0' encoding=''?>" + DOC).getBytes(StandardCharsets.UTF_8), 1, 1);
  }

  @Test
  void readsTheDeclarationLeniently() {
    assertRead(("<?xml version=\"1.0\"?>" + DOC).getBytes(StandardCharsets.UTF_8));
    assertRead(
        ("<?xml version='1.0' encoding = \"us-ascii\" ?>" + DOC).getBytes(StandardCharsets.UTF_8));
    assertRead(("<?xml-stylesheet href='x'?>" + DOC).getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void aTruncatedCharacterAtTheEndIsAnEncodingError() {
    byte[] doc = (DOC + "<!--").getBytes(StandardCharsets.UTF_8);
    GmlSnapshot result = read(concat(doc, bytes(0xC3)));
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsExactly(ProblemCode.ENCODING_ERROR);
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.INCOMPLETE);
  }

  @Test
  void anUndecodableFirstByteIsNotRead() {
    assertEncodingError(concat(bytes(0xFF, 0x3C), DOC.getBytes(StandardCharsets.UTF_8)), 1, 1);
  }

  @Test
  void positionsCountCodePointsAndLineBreaks() {
    String doc =
        "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\">\r\n"
            + "<!-- 😀 -->\r"
            + "😀<b gml:id=\"b\"/>\n<c gml:id=\"c\"/></a>";
    GmlSnapshot result = read(doc.getBytes(StandardCharsets.UTF_8));
    assertThat(result.objects())
        .extracting(GmlObject::gmlId, GmlObject::line, GmlObject::column)
        .containsExactly(tuple("b", 3, 2), tuple("c", 4, 1));
  }
}
