package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * PROJ-9 AC-4: the seven end-to-end fixtures are derived from one valid base, each by exactly one
 * change, and kept byte-exact. Each variant is rebuilt here from the base and compared byte by
 * byte, so a fixture cannot drift from its base unnoticed.
 */
class E2eFixturesTest {

  private static final String CODELIST = "http://inspire.ec.europa.eu/codelist/";
  private static final String HEAD_END = "numberMatched=\"";
  private static final Pattern MEMBER =
      Pattern.compile("  <wfs:member>\n    <([a-z-]+:[A-Za-z]+) gml:id=.*?  </wfs:member>\n", 32);

  private static String base() {
    return new String(E2e.read(E2e.FIXTURES.resolve("valid/road-network.gml")), UTF_8);
  }

  private static String committed(String fixture, String file) {
    return new String(E2e.read(E2e.FIXTURES.resolve(fixture).resolve(file)), UTF_8);
  }

  /** Replaces the only occurrence of {@code from}. */
  private static String once(String text, String from, String to) {
    assertThat(text.split(Pattern.quote(from), -1)).as("occurrences of %s", from).hasSize(2);
    return text.replace(from, to);
  }

  @Test
  void theFolderHoldsExactlyTheEightSnapshots() throws IOException {
    List<String> found = new ArrayList<>();
    try (Stream<Path> files = Files.walk(E2e.FIXTURES)) {
      files
          .filter(Files::isRegularFile)
          .forEach(f -> found.add(E2e.FIXTURES.relativize(f).toString().replace('\\', '/')));
    }
    List<String> expected = new ArrayList<>();
    E2e.ALL.forEach(f -> f.files().forEach(file -> expected.add(f.name() + "/" + file)));
    assertThat(found).containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  void theBaseIsASmallEtrs89RoadNetworkWithTheFourNetworkProperties() {
    String base = base();
    assertThat(base)
        .startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<wfs:FeatureCollection");
    assertThat(base).doesNotContain("\r").doesNotContain("xsi:schemaLocation");
    Map<String, Integer> counts = memberCounts(base);
    assertThat(counts)
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                "tn-ro:RoadLink", 10,
                "tn-ro:RoadNode", 11,
                "tn-ro:FormOfWay", 10,
                "tn-ro:RoadSurfaceCategory", 10,
                "tn:TrafficFlowDirection", 10,
                "tn:AccessRestriction", 10));
    assertThat(base).contains("numberMatched=\"61\" numberReturned=\"61\"");
    Matcher srs = Pattern.compile("srsName=\"([^\"]+)\"").matcher(base);
    int geometries = 0;
    while (srs.find()) {
      assertThat(srs.group(1)).isEqualTo("http://www.opengis.net/def/crs/EPSG/0/4258");
      geometries++;
    }
    assertThat(geometries).isEqualTo(21);
  }

  @Test
  void schemaErrorPutsOneEndNodeAfterItsStartNode() {
    String end = "      <net:endNode xlink:href=\"#RoadNode_3\"/>\n";
    String start = "      <net:startNode xlink:href=\"#RoadNode_2\"/>\n";
    String derived = once(base(), end + start, start + end);
    assertThat(committed("schema-error", "road-network.gml")).isEqualTo(derived);
  }

  @Test
  void wrongDirectionCodeHasOneDirectionOutsideLinkDirectionValue() {
    String base = base();
    String from = "<tn:direction xlink:href=\"" + CODELIST + "LinkDirectionValue/inDirection\"/>";
    int first = base.indexOf(from);
    assertThat(first).isPositive();
    String derived =
        base.substring(0, first)
            + "<tn:direction xlink:href=\""
            + CODELIST
            + "LinkDirectionValue/forward\"/>"
            + base.substring(first + from.length());
    assertThat(committed("wrong-direction-code", "road-network.gml")).isEqualTo(derived);
  }

  @Test
  void unknownFormOfWayMisspellsOneOfTenCodes() {
    String base = base();
    assertThat(base.split(Pattern.quote("<tn-ro:formOfWay "), -1)).hasSize(11);
    String derived =
        once(base, CODELIST + "FormOfWayValue/motorway\"", CODELIST + "FormOfWayValue/motorwya\"");
    assertThat(committed("unknown-form-of-way", "road-network.gml")).isEqualTo(derived);
  }

  @Test
  void danglingNodeHasOneEndNodeToANodeThatDoesNotExist() {
    String base = base();
    assertThat(base).doesNotContain("gml:id=\"RoadNode_99\"");
    String derived =
        once(
            base,
            "<net:endNode xlink:href=\"#RoadNode_8\"/>",
            "<net:endNode xlink:href=\"#RoadNode_99\"/>");
    assertThat(committed("dangling-node", "road-network.gml")).isEqualTo(derived);
  }

  @Test
  void nodeWithinAndNodeBeyondMoveTheLastNode9And11MillimetresNorth() {
    String base = base();
    // RoadNode_11 ends only RoadLink_10, whose last vertex stays at 50.10 8.00
    assertThat(base).contains("50.095 8.005 50.10 8.00</gml:posList>");
    String pos = "<gml:pos>50.10 8.00</gml:pos>";
    for (Map.Entry<String, String> e :
        Map.of("node-within", "50.1000000809", "node-beyond", "50.1000000989").entrySet()) {
      String derived = once(base, pos, "<gml:pos>" + e.getValue() + " 8.00</gml:pos>");
      assertThat(committed(e.getKey(), "road-network.gml")).isEqualTo(derived);
    }
    assertThat(northMillimetres(50.10, 50.1000000809)).isBetween(8.95, 9.05);
    assertThat(northMillimetres(50.10, 50.1000000989)).isBetween(10.95, 11.05);
  }

  /** Length of a short meridian arc on GRS80 (ETRS89), in millimetres. */
  private static double northMillimetres(double fromLat, double toLat) {
    double a = 6378137.0;
    double f = 1 / 298.257222101;
    double e2 = f * (2 - f);
    double sin = Math.sin(Math.toRadians(fromLat));
    double meridian = a * (1 - e2) / Math.pow(1 - e2 * sin * sin, 1.5);
    return meridian * Math.toRadians(toLat - fromLat) * 1000;
  }

  @Test
  void splitHasTheBaseInLinksNodesAndPropertiesFiles() {
    String base = base();
    int start = base.indexOf("  <wfs:member>");
    String head = base.substring(0, start);
    String tail = "</wfs:FeatureCollection>\n";
    assertThat(base).endsWith(tail);
    Map<String, StringBuilder> files = new TreeMap<>();
    Map<String, Integer> counts = new TreeMap<>();
    Matcher member = MEMBER.matcher(base);
    int expectedStart = start;
    while (member.find()) {
      assertThat(member.start()).isEqualTo(expectedStart);
      expectedStart = member.end();
      String file =
          switch (member.group(1)) {
            case "tn-ro:RoadLink" -> "road-links.gml";
            case "tn-ro:RoadNode" -> "road-nodes.gml";
            default -> "network-properties.gml";
          };
      files.computeIfAbsent(file, k -> new StringBuilder()).append(member.group());
      counts.merge(file, 1, Integer::sum);
    }
    assertThat(base.substring(expectedStart)).isEqualTo(tail);
    assertThat(files).hasSize(3);
    for (Map.Entry<String, StringBuilder> e : files.entrySet()) {
      String n = Integer.toString(java.util.Objects.requireNonNull(counts.get(e.getKey())));
      String fileHead =
          head.replace(
              HEAD_END + "61\" numberReturned=\"61\"",
              HEAD_END + n + "\" numberReturned=\"" + n + "\"");
      assertThat(committed("split", e.getKey()))
          .as(e.getKey())
          .isEqualTo(fileHead + e.getValue() + tail);
    }
    // References across files are local #id references
    assertThat(committed("split", "road-links.gml")).contains("xlink:href=\"#RoadNode_1\"");
    assertThat(committed("split", "network-properties.gml"))
        .contains("<net:element xlink:href=\"#RoadLink_1\"/>");
  }

  private static Map<String, Integer> memberCounts(String text) {
    Map<String, Integer> counts = new TreeMap<>();
    Matcher member = MEMBER.matcher(text);
    while (member.find()) {
      counts.merge(member.group(1), 1, Integer::sum);
    }
    return counts;
  }
}
