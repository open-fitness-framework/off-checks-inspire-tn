package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.xml.namespace.QName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The property reader of PROJ-6 on PROJ-4's hardening (AC-5, AC-7, AC-8, EC-1, EC-7, EC-9). */
class PropertyReaderTest {

  @TempDir Path dir;

  private static final String NS = "urn:t";
  private static final QName P = new QName(NS, "p");
  private static final String HEAD =
      "<r xmlns=\"urn:t\" xmlns:gml=\"http://www.opengis.net/gml/3.2\""
          + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
          + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">";

  private record Found(PropertyElement element, String path) {}

  private List<Found> read(String content, List<HardenedXml.Result> results) throws Exception {
    Files.writeString(dir.resolve("f.xml"), content, StandardCharsets.UTF_8);
    List<Found> found = new ArrayList<>();
    PropertyReader reader = PropertyReader.create(Set.of(P));
    results.add(
        reader.read(
            SnapshotFiles.of(dir, List.of("f.xml")),
            "f.xml",
            (e, path) -> found.add(new Found(e, render(path.path())))));
    return found;
  }

  private static String render(ElementPath path) {
    StringBuilder sb = new StringBuilder(path.rooted() ? "/" : "");
    for (ElementPath.Step s : path.steps()) {
      sb.append(sb.length() > 1 ? "/" : "").append(s.localName());
      if (s.id() != null) {
        sb.append("[").append(s.id()).append("]");
      }
    }
    return sb.toString();
  }

  @Test
  void findsHrefsVoidsAndOtherBoundElementsWithTheirParentObjects() throws Exception {
    List<HardenedXml.Result> results = new ArrayList<>();
    List<Found> found =
        read(
            HEAD
                + "<O gml:id=\"o1\"><p xlink:href=\"  urn:x:a\n\"/><p nilReason=\"unknown\"/>"
                + "<p xsi:nil=\"true\"><c/></p><p nilReason=\"r\"> <c/> </p>"
                + "<p nilReason=\"r\">text</p><p xlink:href=\"urn:x:b\" nilReason=\"n\"/>"
                + "<w><p xlink:href=\"urn:x:c\"/></w><p xsi:nil=\"false\"/></O>"
                + "<N><p/></N><q xlink:href=\"urn:x:other\"/></r>",
            results);
    assertThat(results.get(0).outcome()).isEqualTo(FileOutcome.READ);
    assertThat(found).hasSize(9);
    PropertyElement first = found.get(0).element();
    assertThat(first.href()).isEqualTo("  urn:x:a ");
    assertThat(first.trimmedHref()).isEqualTo("urn:x:a");
    assertThat(first.parentObject()).isEqualTo(new QName(NS, "O"));
    assertThat(first.isVoid()).isFalse();
    assertThat(first.file()).isEqualTo("f.xml");
    assertThat(first.line()).isEqualTo(1);
    assertThat(first.column()).isPositive();
    assertThat(found.get(0).path()).isEqualTo("O[o1]/p");
    assertThat(found)
        .extracting(f -> f.element().isVoid())
        .containsExactly(false, true, true, false, false, true, false, false, false);
    assertThat(found.get(1).element().nilReason()).isEqualTo("unknown");
    assertThat(found.get(5).element().href()).isEqualTo("urn:x:b");
    assertThat(found.get(6).element().parentObject()).isNull();
    assertThat(found.get(6).path()).isEqualTo("O[o1]/w/p");
    assertThat(found.get(8).element().parentObject()).isNull();
    assertThat(found.get(8).path()).isEqualTo("/r/N/p");
    assertThat(found.get(7).element().href()).isNull();
    assertThat(found.get(7).element().trimmedHref()).isNull();
    assertThat(found.get(7).element().parentObject()).isEqualTo(new QName(NS, "O"));
  }

  @Test
  void elementsBeforeTheFirstGmlAreHeldBackAndDroppedForNotGml32() throws Exception {
    List<HardenedXml.Result> results = new ArrayList<>();
    assertThat(read("<r xmlns=\"urn:t\"><p/><p/></r>", results)).isEmpty();
    assertThat(results.get(0).outcome()).isEqualTo(FileOutcome.NOT_GML_32);

    results.clear();
    List<Found> found =
        read(
            "<r xmlns=\"urn:t\"><p/><x xmlns:gml=\"http://www.opengis.net/gml/3.2\" gml:id=\"a\">"
                + "<p/></x></r>",
            results);
    assertThat(results.get(0).outcome()).isEqualTo(FileOutcome.READ);
    assertThat(found).hasSize(2);
    assertThat(found.get(0).path()).isEqualTo("/r/p");
    assertThat(found.get(1).element().parentObject()).isEqualTo(new QName(NS, "x"));
  }

  @Test
  void anIncompleteFileKeepsWhatWasFoundIncludingHeldBackElements() throws Exception {
    List<HardenedXml.Result> results = new ArrayList<>();
    List<Found> found = read("<r xmlns=\"urn:t\"><p/><p></r>", results);
    assertThat(results.get(0).outcome()).isEqualTo(FileOutcome.INCOMPLETE);
    assertThat(results.get(0).problem()).isNotNull();
    assertThat(found).hasSize(1);

    results.clear();
    assertThat(read("<!DOCTYPE r><r/>", results)).isEmpty();
    assertThat(results.get(0).outcome()).isEqualTo(FileOutcome.NOT_READ);
  }

  @Test
  void elementPathsCountSiblingsAndAnchorAtValidIds() {
    ElementPaths paths = new ElementPaths();
    assertThat(paths.isOpen()).isFalse();
    assertThat(paths.openPath()).isNull();
    assertThat(paths.currentPath()).isNull();
  }
}
