package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PROJ-14: the lean index of the first pass (hashed ids per snapshot and per file, identifiers,
 * counts) and the order in which the second pass hands on what it reads.
 */
class LeanIndexTest {

  private static final QName LINK = new QName("urn:x-test:tn", "Link");
  private static final QName NODE = new QName("urn:x-test:tn", "Node");

  @TempDir Path dir;

  private static String doc(String members) {
    return Snapshots.collection(members);
  }

  @Test
  void anIdInSeveralFilesIsFoundPerFileAndIsAmbiguousAcrossFiles() throws Exception {
    SnapshotFiles files =
        Snapshots.in(dir)
            .file("a.gml", doc("<tn:Link gml:id=\"x\"/><tn:Link gml:id=\"y\"/>"))
            .file("b.gml", doc("<tn:Node gml:id=\"x\"/>\n<tn:Node gml:id=\"x\"/>"))
            .file("c.gml", doc("<tn:Node gml:id=\"x\"/>"))
            .directory();
    GmlSnapshot s = GmlReader.create().read(files);
    assertThat(s.byId(0, "x")).isEqualTo(new ObjectMatch(1, 0, LINK));
    assertThat(s.byId(1, "x")).isEqualTo(ObjectMatch.SEVERAL);
    assertThat(s.byId(2, "x")).isEqualTo(new ObjectMatch(1, 4, NODE));
    assertThat(s.byId(1, "y")).isEqualTo(ObjectMatch.NONE);
    assertThat(s.byId("x")).isEqualTo(ObjectMatch.SEVERAL);
    assertThat(s.byId("y")).isEqualTo(new ObjectMatch(1, 1, LINK));
    assertThat(s.byId("z")).isEqualTo(ObjectMatch.NONE);
    assertThat(s.idsInSeveralFiles()).isEqualTo(1);
    assertThat(s.objectCount()).isEqualTo(5);
    assertThat(s.firstObject(1)).isEqualTo(2);
    assertThat(s.objectEnd(1)).isEqualTo(4);
    assertThat(s.objectEnd(2)).isEqualTo(5);
    assertThat(s.holds(0, List.of(LINK))).isTrue();
    assertThat(s.holds(1, List.of(LINK))).isFalse();
    assertThat(s.holds(1, List.of(new QName("urn:x", "Unknown"), NODE))).isTrue();
    assertThat(s.fileNumber("c.gml")).isEqualTo(2);
    assertThat(s.fileNumber("d.gml")).isEqualTo(-1);
    // the duplicate in the second file points at the first object of that file
    assertThat(s.problems())
        .extracting(ReadingProblem::code, ReadingProblem::file, ReadingProblem::line)
        .containsExactly(tuple(ProblemCode.DUPLICATE_GML_ID, "b.gml", 2));
    assertThat(s.problems().get(0).message()).contains("gml:id x");
  }

  @Test
  void identifiersAreCountedPerObjectAndValue() throws Exception {
    SnapshotFiles files =
        Snapshots.in(dir)
            .file(
                "a.gml",
                doc(
                    "<tn:Link gml:id=\"l\"><gml:identifier codeSpace=\"c\">v</gml:identifier>"
                        + "<gml:identifier>v</gml:identifier>"
                        + "<gml:identifier>w</gml:identifier></tn:Link>"
                        + "<tn:Node gml:id=\"n\"><gml:identifier>w</gml:identifier></tn:Node>"
                        + "<tn:Node gml:id=\"1bad\"><gml:identifier>u</gml:identifier></tn:Node>"))
            .directory();
    GmlSnapshot s = GmlReader.create().read(files);
    assertThat(s.objectsWithIdentifiers()).isEqualTo(3);
    assertThat(s.identifiersHeldBySeveralObjects()).isEqualTo(1);
    assertThat(s.byIdentifier("v")).isEqualTo(new ObjectMatch(1, 0, LINK));
    assertThat(s.byIdentifier("w")).isEqualTo(ObjectMatch.SEVERAL);
    // an object with an invalid gml:id is not found by id, but by its identifier
    assertThat(s.byId("1bad")).isEqualTo(ObjectMatch.NONE);
    assertThat(s.byIdentifier("u")).isEqualTo(new ObjectMatch(1, 2, NODE));
  }

  /** What the second pass hands on, as text, in order. */
  private static List<String> events(Path dir, String content) throws Exception {
    SnapshotFiles files = Snapshots.in(dir).file("a.gml", content).directory();
    GmlReader reader = GmlReader.create();
    GmlSnapshot s = reader.read(files);
    List<String> events = new ArrayList<>();
    reader.stream(
        s,
        0,
        new GmlReader.Sink() {
          @Override
          public void reference(Reference r, @Nullable QName outer, boolean onVoid) {
            events.add(
                "ref "
                    + r.value()
                    + (onVoid ? " void" : "")
                    + " in "
                    + (outer == null ? "-" : outer.getLocalPart()));
          }

          @Override
          public void voidProperty(VoidProperty v, @Nullable QName outer) {
            events.add("void " + v.element().getLocalPart());
          }

          @Override
          public void identifier(Identifier i) {
            events.add("identifier " + i.value());
          }
        });
    return events;
  }

  @Test
  void theSecondPassHandsOnReferencesInStartTagOrderAndKnowsVoidOnes() throws Exception {
    assertThat(
            events(
                dir,
                doc(
                    "<tn:Link gml:id=\"l\">"
                        + "<tn:a xlink:href=\"#1\" nilReason=\"unknown\"><tn:b xlink:href=\"#2\"/></tn:a>"
                        + "<tn:c xlink:href=\"#3\" nilReason=\"unknown\"> </tn:c>"
                        + "<tn:d xlink:href=\"#4\" xsi:nil=\"true\"/>"
                        + "<tn:e xlink:href=\"#5\" nilReason=\"x\">text</tn:e>"
                        + "<tn:f xlink:href=\"#6\" nilReason=\"x\"/>"
                        + "<gml:identifier xlink:href=\"#7\" nilReason=\"x\"/>"
                        + "<tn:Node gml:id=\"n\"><tn:g xlink:href=\"#8\"/></tn:Node>"
                        + "</tn:Link>"
                        // left open: the file ends badly, the waiting reference is not void
                        + "<tn:h xlink:href=\"#9\" nilReason=\"x\">")))
        .containsExactly(
            "ref #1 in Link",
            "ref #2 in Link",
            "ref #3 void in Link",
            "void c",
            "ref #4 void in Link",
            "void d",
            "ref #5 in Link",
            "ref #6 void in Link",
            "void f",
            "ref #7 void in Link",
            "void identifier",
            "identifier ",
            "ref #8 in Node",
            "ref #9 in -");
  }

  @Test
  void theSecondPassReadsNothingOfFilesTheFirstPassDidNotRead() throws Exception {
    SnapshotFiles files =
        Snapshots.in(dir)
            .file("a.gml", "<x xmlns:xlink=\"http://www.w3.org/1999/xlink\" xlink:href=\"#a\"/>")
            .directory(List.of("a.gml", "missing.gml"));
    GmlReader reader = GmlReader.create();
    GmlSnapshot s = reader.read(files);
    List<Object> seen = new ArrayList<>();
    for (int f = 0; f < 2; f++) {
      reader.stream(
          s,
          f,
          new GmlReader.Sink() {
            @Override
            public void reference(Reference r, @Nullable QName outer, boolean onVoid) {
              seen.add(r);
            }
          });
    }
    assertThat(s.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_GML_32, FileOutcome.NOT_READ);
    assertThat(seen).isEmpty();
  }

  @Test
  void aMatchChecksItsComponents() {
    assertThatThrownBy(() -> new ObjectMatch(1, -1, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ObjectMatch(3, -1, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ObjectMatch(2, 1, LINK))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(ObjectMatch.NONE.isEmpty()).isTrue();
    assertThat(ObjectMatch.SEVERAL.isEmpty()).isFalse();
  }
}
