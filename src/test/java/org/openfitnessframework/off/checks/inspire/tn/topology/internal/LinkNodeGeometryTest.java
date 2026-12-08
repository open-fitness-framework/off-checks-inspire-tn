package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.ETRS89;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.UTM32N;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.gml;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.lineString;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.link;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.member;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.node;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.nodeWith;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.point;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.string;
import static org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.text;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.topology.internal.Runs.Run;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;

/** AC-5 to AC-16 and the edge cases, through direct runs of the check. */
class LinkNodeGeometryTest {

  @TempDir Path tmp;

  /** Two links N_1 -> N_2 -> N_3 in ETRS89, and their three nodes. */
  private static final String VALID =
      gml(
          link("L_1", "50.0 8.0 50.1 8.1", 1, 2),
          link("L_2", "50.1 8.1 50.2 8.2", 2, 3),
          node(1, "50.0 8.0"),
          node(2, "50.1 8.1"),
          node(3, "50.2 8.2"));

  private Run run(String content) throws Exception {
    return Runs.setup().file("network.gml", content).run(tmp);
  }

  /** One link from N_1 to N_2 with the given centreline, nodes at 50.0 8.0 and 50.1 8.1. */
  private Run oneLink(String centreline) throws Exception {
    return run(
        gml(link("L_1", centreline, "#N_1", "#N_2"), node(1, "50.0 8.0"), node(2, "50.1 8.1")));
  }

  /** The not-assessable code of the start of the only link. */
  private static String startCode(Run run) {
    return run.codes().get(0);
  }

  private static JsonObject occurrence(Run run, int group) {
    return run.occurrences(group).get(0);
  }

  // ---- links, ends and outcome --------------------------------------------------------------

  @Test
  void aValidNetworkPasses() throws Exception {
    Run run = run(VALID);
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.limitations()).isEmpty();
    assertThat(run.count("links")).isEqualTo(2);
    assertThat(run.count("ends")).isEqualTo(4);
    assertThat(run.count("endsAssessed")).isEqualTo(4);
    assertThat(run.count("within")).isEqualTo(4);
    assertThat(run.detail("links")).isEqualTo(2);
    assertThat(run.detail("within")).isEqualTo(4);
    assertThat(run.histogram()).containsExactly(4L, 0L, 0L, 0L, 0L, 0L, 0L);
    assertThat(run.groups()).isEmpty();
  }

  @Test
  void anEndBeyondTheToleranceFailsWithItsDistanceAndBothPositions() throws Exception {
    Run run =
        run(
            gml(
                link("L_1", "50.0 8.0 50.1 8.1", 1, 2),
                node(1, "50.0 8.0"),
                node(2, "50.1000053941 8.1")));
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.count("beyond")).isEqualTo(1);
    assertThat(run.codes()).containsExactly("ENDPOINT_BEYOND_TOLERANCE");
    assertThat(run.messages())
        .containsExactly(
            "tn-ro:RoadLink end: last point of the centreline is beyond the tolerance from the"
                + " node of net:endNode");
    assertThat(string(member(run.groups().get(0), "kind"))).isEqualTo("failure");
    JsonObject o = occurrence(run, 0);
    assertThat(text(member(o, "distance"))).isEqualTo("0.600");
    assertThat(string(member(o, "node"))).isEqualTo("#N_2");
    assertThat(string(member(o, "path"))).isEqualTo("tn-ro:RoadLink[@gml:id='L_1']");
    assertThat(string(member(o, "linkPoint", "position"))).isEqualTo("50.1 8.1");
    assertThat(string(member(o, "linkPoint", "srsName"))).isEqualTo(ETRS89);
    assertThat(string(member(o, "nodePoint", "position"))).isEqualTo("50.1000053941 8.1");
    assertThat(run.histogram()).containsExactly(1L, 0L, 0L, 1L, 0L, 0L, 0L);
  }

  @Test
  void aDistanceEqualToTheToleranceIsWithin() throws Exception {
    Run run =
        run(
            gml(
                link("L_1", lineString("500000 5540000 500000 5541000", UTM32N), "#N_1", "#N_2"),
                node(1, "500000 5540000", UTM32N),
                node(2, "500000 5541000.5", UTM32N)));
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.histogram()).containsExactly(1L, 0L, 0L, 1L, 0L, 0L, 0L);
  }

  @Test
  void aLinkDrawnBackwardsIsSwappedOnce() throws Exception {
    Run run =
        run(gml(link("L_1", "50.1 8.1 50.0 8.0", 1, 2), node(1, "50.0 8.0"), node(2, "50.1 8.1")));
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.codes()).containsExactly("ENDS_SWAPPED");
    assertThat(run.count("swappedLinks")).isEqualTo(1);
    assertThat(run.count("beyond")).isZero();
    assertThat(run.count("endsAssessed")).isEqualTo(2);
    assertThat(run.histogram()).containsExactly(0L, 0L, 0L, 0L, 0L, 0L, 2L);
    JsonObject o = occurrence(run, 0);
    assertThat(string(member(o, "start", "node"))).isEqualTo("#N_1");
    assertThat(string(member(o, "start", "linkPoint", "position"))).isEqualTo("50.1 8.1");
    assertThat(string(member(o, "end", "nodePoint", "position"))).isEqualTo("50.1 8.1");
    assertThat(text(member(o, "end", "distance"))).isEqualTo(text(member(o, "start", "distance")));
    assertThat(run.messages().get(0))
        .isEqualTo(
            "tn-ro:RoadLink: first and last point of the centreline lie within the tolerance of"
                + " the nodes of net:endNode and net:startNode, the link is drawn in the opposite"
                + " direction");
  }

  @Test
  void aLinkWithTheSameStartAndEndNodeIsNeverSwapped() throws Exception {
    Run run = run(gml(link("L_1", "50.1 8.1 50.1 8.1", 1, 1), node(1, "50.0 8.0")));
    assertThat(run.codes())
        .containsExactly("ENDPOINT_BEYOND_TOLERANCE", "ENDPOINT_BEYOND_TOLERANCE");
    assertThat(run.count("swappedLinks")).isZero();
  }

  @Test
  void eachEndOfAClosedLoopIsJudgedAgainstItsOwnNode() throws Exception {
    Run run =
        run(
            gml(
                link("L_1", "50.0 8.0 50.1 8.1 50.0 8.0", 1, 2),
                node(1, "50.0 8.0"),
                node(2, "50.0 8.0")));
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    Run far =
        run(
            gml(
                link("L_1", "50.0 8.0 50.1 8.1 50.0 8.0", 1, 2),
                node(1, "50.0 8.0"),
                node(2, "50.1 8.1")));
    assertThat(far.codes()).containsExactly("ENDPOINT_BEYOND_TOLERANCE");
  }

  @Test
  void aSwapNeedsBothCrossedPointsWithinTheTolerance() throws Exception {
    Run run =
        run(gml(link("L_1", "50.1 8.1 50.0 8.0", 1, 2), node(1, "50.0 8.0"), node(2, "50.2 8.2")));
    assertThat(run.codes())
        .containsExactly("ENDPOINT_BEYOND_TOLERANCE", "ENDPOINT_BEYOND_TOLERANCE");
  }

  @Test
  void noLinkIsInapplicable() throws Exception {
    Run run = run(gml(node(1, "50.0 8.0")));
    assertThat(run.outcome()).isEqualTo(Outcome.INAPPLICABLE);
    assertThat(run.limitations()).isEmpty();
  }

  @Test
  void linksWithoutAnyAssessableEndAreInconclusive() throws Exception {
    Run run = run(gml(link("L_1", "50.0 8.0 50.1 8.1", 1, 2)));
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(run.limitations()).containsExactly("NO_ASSESSABLE_LINK");
    assertThat(run.evidence()).contains("\"limitation\": \"NO_ASSESSABLE_LINK\"");
    assertThat(run.notAssessable("NODE_NOT_RESOLVED")).isEqualTo(2);
    assertThat(string(member(run.groups().get(0), "kind"))).isEqualTo("notAssessable");
    assertThat(run.messages())
        .containsExactly(
            "tn-ro:RoadLink start (net:startNode): not assessable, the node reference does not"
                + " resolve to one object",
            "tn-ro:RoadLink end (net:endNode): not assessable, the node reference does not resolve"
                + " to one object");
    assertThat(string(member(occurrence(run, 0), "node"))).isEqualTo("#N_1");
  }

  @Test
  void aPassWithEndsNotAssessableHasALimitation() throws Exception {
    Run run =
        run(
            gml(
                link("L_1", "50.0 8.0 50.1 8.1", 1, 2),
                link("L_2", "50.1 8.1 50.2 8.2", 2, 3),
                node(1, "50.0 8.0"),
                node(2, "50.1 8.1")));
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.limitations()).containsExactly("LINKS_NOT_ASSESSABLE");
    assertThat(run.count("notAssessable")).isEqualTo(1);
    assertThat(run.detail("notAssessable")).isEqualTo(1);
  }

  // ---- node references ----------------------------------------------------------------------

  @Test
  void nodeReferenceProblemsMakeEndsNotAssessable() throws Exception {
    String links =
        "<tn-ro:RoadLink gml:id=\"L_1\"><net:centrelineGeometry>"
            + lineString("50.0 8.0 50.1 8.1", ETRS89)
            + "</net:centrelineGeometry><net:endNode xsi:nil=\"true\" nilReason=\"unknown\"/>"
            + "</tn-ro:RoadLink>";
    String l2 =
        "<tn-ro:RoadLink gml:id=\"L_2\"><net:centrelineGeometry>"
            + lineString("50.0 8.0 50.1 8.1", ETRS89)
            + "</net:centrelineGeometry><net:startNode nilReason=\"unknown\"/>"
            + "<net:endNode><tn-ro:RoadNode/></net:endNode></tn-ro:RoadLink>";
    Run run =
        run(
            gml(
                links,
                l2,
                link("L_3", lineString("50.0 8.0 50.1 8.1", ETRS89), "https://x.example/n", "#L_1"),
                node(1, "50.0 8.0")));
    assertThat(run.notAssessable("NODE_MISSING")).isEqualTo(2);
    assertThat(run.notAssessable("NODE_VOID")).isEqualTo(2);
    assertThat(run.notAssessable("NODE_EXTERNAL")).isEqualTo(1);
    assertThat(run.notAssessable("NODE_WRONG_TYPE")).isEqualTo(1);
    assertThat(run.codes())
        .containsExactly(
            "NODE_MISSING",
            "NODE_VOID",
            "NODE_VOID",
            "NODE_MISSING",
            "NODE_EXTERNAL",
            "NODE_WRONG_TYPE");
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
  }

  @Test
  void nodeReferencesResolveWithTheStatementsResolutionParameters() throws Exception {
    String links =
        gml(
            link("L_1", lineString("50.0 8.0 50.1 8.1", ETRS89), "#N_1", "#N_2"),
            link(
                "L_2",
                lineString("50.1 8.1 50.2 8.2", ETRS89),
                "https://data.example.org/tn/N_2",
                "nodes.gml#N_3"));
    String nodes =
        gml(
            node(1, "50.0 8.0"),
            "<tn-ro:RoadNode gml:id=\"N_2\"><net:inspireId><base:Identifier><base:localId>N_2"
                + "</base:localId><base:namespace>https://data.example.org/tn</base:namespace>"
                + "</base:Identifier></net:inspireId><net:geometry>"
                + point("50.1 8.1", ETRS89)
                + "</net:geometry></tn-ro:RoadNode>",
            node(3, "50.2 8.2"));
    String prefix = "\"internalUriPrefixes\": [\"https://data.example.org/tn/\"]";
    String rule =
        "\"identifierRules\": [{\"property\": "
            + Runs.name(Runs.NET, "inspireId")
            + ", \"parts\": ["
            + Runs.name(Runs.BASE, "namespace")
            + ", "
            + Runs.name(Runs.BASE, "localId")
            + "], \"template\": \"{namespace}/{localId}\"}]";
    Run file = Runs.setup().file("links.gml", links).file("nodes.gml", nodes).run(tmp);
    assertThat(file.notAssessable("NODE_NOT_RESOLVED")).isEqualTo(2);
    assertThat(file.notAssessable("NODE_EXTERNAL")).isEqualTo(1);
    Run snapshot =
        Runs.setup()
            .file("links.gml", links)
            .file("nodes.gml", nodes)
            .parameter("\"fragmentScope\": \"snapshot\"")
            .parameter(prefix)
            .parameter(rule)
            .run(tmp);
    assertThat(snapshot.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(snapshot.limitations()).isEmpty();
    assertThat(snapshot.evidence())
        .contains("\"fragmentScope\": \"snapshot\"")
        .contains("\"template\": \"{namespace}/{localId}\"");
  }

  @Test
  void aNodeReferenceThatIsNoPlainIdentifierIsMasked() throws Exception {
    Run run =
        run(
            gml(
                link("L_1", lineString("50.0 8.0 50.1 8.1", ETRS89), "#N 1", "#N_2"),
                node(2, "50.1 8.1")));
    assertThat(string(member(occurrence(run, 0), "node"))).isEqualTo("{value}");
  }

  // ---- geometries ---------------------------------------------------------------------------

  @Test
  void lineStringsWithPosSequencesAndInheritedSrsNameAreRead() throws Exception {
    Run run =
        oneLink(
            "<gml:LineString gml:id=\"G\" srsName=\" "
                + ETRS89
                + " \"><gml:name>x</gml:name><gml:pos>50.0 8.0</gml:pos><gml:pos>50.05 8.05</gml:pos>"
                + "<gml:pos srsDimension=\"2\">50.1 8.1</gml:pos></gml:LineString>");
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void curvesReadTheFirstAndLastPointOfTheirSegments() throws Exception {
    String curve =
        "<gml:Curve gml:id=\"C\" srsName=\""
            + ETRS89
            + "\"><gml:segments>"
            + "<gml:LineStringSegment><gml:posList>50.0 8.0 50.02 8.02</gml:posList>"
            + "</gml:LineStringSegment>"
            + "<gml:Arc><gml:posList>50.02 8.02 50.05 8.06 50.06 8.06</gml:posList></gml:Arc>"
            + "<gml:ArcString><gml:posList>50.06 8.06 50.07 8.07 50.08 8.08</gml:posList>"
            + "</gml:ArcString>"
            + "<gml:ArcByBulge><gml:posList>50.08 8.08 50.085 8.085</gml:posList>"
            + "<gml:bulge>1</gml:bulge><gml:normal>1</gml:normal></gml:ArcByBulge>"
            + "<gml:ArcStringByBulge><gml:posList>50.085 8.085 50.09 8.09</gml:posList>"
            + "<gml:bulge>1</gml:bulge><gml:normal>1</gml:normal></gml:ArcStringByBulge>"
            + "<gml:Geodesic><gml:posList>50.09 8.09 50.092 8.092</gml:posList></gml:Geodesic>"
            + "<gml:GeodesicString><gml:pos>50.092 8.092</gml:pos><gml:pos>50.094 8.094</gml:pos>"
            + "</gml:GeodesicString>"
            + "<gml:CubicSpline><gml:posList>50.094 8.094 50.095 8.095 50.096 8.096"
            + "</gml:posList><gml:vectorAtStart>1 0</gml:vectorAtStart>"
            + "<gml:vectorAtEnd>0 1</gml:vectorAtEnd></gml:CubicSpline>"
            + "<gml:Bezier><gml:posList>50.096 8.096 50.098 8.097 50.1 8.1</gml:posList>"
            + "<gml:degree>2</gml:degree></gml:Bezier>"
            + "</gml:segments></gml:Curve>";
    assertThat(oneLink(curve).outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void aCircleEndsWhereItStarts() throws Exception {
    Run run =
        run(
            gml(
                link(
                    "L_1",
                    "<gml:Curve gml:id=\"C\" srsName=\""
                        + ETRS89
                        + "\"><gml:segments><gml:Circle><gml:posList>50.0 8.0 50.1 8.1 50.0 8.2"
                        + "</gml:posList></gml:Circle></gml:segments></gml:Curve>",
                    "#N_1",
                    "#N_2"),
                node(1, "50.0 8.0"),
                node(2, "50.0 8.0")));
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void segmentsWithoutWrittenEndPointsAreUnsupported() throws Exception {
    for (String segment :
        List.of(
            "<gml:ArcByCenterPoint><gml:pos>50.0 8.0</gml:pos><gml:radius uom=\"m\">1</gml:radius>"
                + "<gml:startAngle uom=\"deg\">0</gml:startAngle>"
                + "<gml:endAngle uom=\"deg\">90</gml:endAngle></gml:ArcByCenterPoint>",
            "<gml:BSpline><gml:posList>50.0 8.0 50.1 8.1</gml:posList></gml:BSpline>",
            "<gml:Clothoid/>",
            "<gml:OffsetCurve/>")) {
      Run run =
          oneLink(
              "<gml:Curve gml:id=\"C\" srsName=\""
                  + ETRS89
                  + "\"><gml:segments><gml:LineStringSegment><gml:posList>50.0 8.0 50.1 8.1"
                  + "</gml:posList></gml:LineStringSegment>"
                  + segment
                  + "</gml:segments></gml:Curve>");
      assertThat(startCode(run)).as(segment).isEqualTo("GEOMETRY_UNSUPPORTED");
      assertThat(string(member(occurrence(run, 0), "geometry"))).isEqualTo("link");
      assertThat(run.notAssessable("GEOMETRY_UNSUPPORTED")).isEqualTo(2);
    }
  }

  @Test
  void compositeAndOrientableCurvesNest() throws Exception {
    String reversed =
        "<gml:OrientableCurve gml:id=\"O\" orientation=\"-\"><gml:baseCurve>"
            + "<gml:CompositeCurve gml:id=\"CC\" srsName=\""
            + ETRS89
            + "\"><gml:curveMember>"
            + lineString("50.1 8.1 50.05 8.05", ETRS89)
            + "</gml:curveMember><gml:curveMember><gml:OrientableCurve gml:id=\"O2\""
            + " orientation=\"+\"><gml:baseCurve><gml:LineString gml:id=\"LS\"><gml:posList>"
            + "50.05 8.05 50.0 8.0</gml:posList></gml:LineString></gml:baseCurve>"
            + "</gml:OrientableCurve></gml:curveMember></gml:CompositeCurve></gml:baseCurve>"
            + "</gml:OrientableCurve>";
    assertThat(oneLink(reversed).outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void geometryProblemsMakeBothEndsNotAssessable() throws Exception {
    String srs = " srsName=\"" + ETRS89 + "\"";
    record Case(String code, String centreline) {}
    List<Case> cases =
        List.of(
            new Case("GEOMETRY_MISSING", ""),
            new Case("GEOMETRY_BY_REFERENCE", "<!-- by reference -->"),
            new Case(
                "GEOMETRY_BY_REFERENCE",
                "<gml:CompositeCurve gml:id=\"CC\"><gml:curveMember xlink:href=\"#X\"/>"
                    + "</gml:CompositeCurve>"),
            new Case(
                "GEOMETRY_UNSUPPORTED",
                "<gml:MultiCurve gml:id=\"M\"" + srs + "><gml:curveMember/></gml:MultiCurve>"),
            new Case("GEOMETRY_UNSUPPORTED", "<gml:Point gml:id=\"P\"" + srs + "/>"),
            new Case("GEOMETRY_UNSUPPORTED", "<other/>"),
            new Case(
                "GEOMETRY_UNSUPPORTED",
                "<gml:LineString gml:id=\"G\""
                    + srs
                    + "><gml:coordinates>50,8 51,9</gml:coordinates></gml:LineString>"),
            new Case(
                "GEOMETRY_UNSUPPORTED",
                "<gml:LineString gml:id=\"G\""
                    + srs
                    + "><gml:pointProperty xlink:href=\"#P\"/><gml:pos>50 8</gml:pos>"
                    + "</gml:LineString>"),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 abc", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 NaN", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 INF", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 1e999", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 8.1d", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 0x1p3", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 1e", ETRS89)),
            new Case("GEOMETRY_INVALID", lineString("50.0 8.0 50.1 .", ETRS89)),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:LineString gml:id=\"G\""
                    + srs
                    + " srsDimension=\"1\"><gml:posList>50 8 50 8</gml:posList></gml:LineString>"),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:LineString gml:id=\"G\""
                    + srs
                    + "><gml:pos srsDimension=\"two\">50 8</gml:pos><gml:pos>50 8</gml:pos>"
                    + "</gml:LineString>"),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:LineString gml:id=\"G\""
                    + srs
                    + "><gml:pos>50 8 1</gml:pos><gml:pos>50 8</gml:pos></gml:LineString>"),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:Curve gml:id=\"C\"" + srs + "><gml:segments/></gml:Curve>"),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:CompositeCurve gml:id=\"CC\""
                    + srs
                    + "><gml:curveMember/></gml:CompositeCurve>"),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:OrientableCurve gml:id=\"O\" orientation=\"x\"><gml:baseCurve>"
                    + lineString("50.0 8.0 50.1 8.1", ETRS89)
                    + "</gml:baseCurve></gml:OrientableCurve>"),
            new Case(
                "GEOMETRY_INVALID",
                "<gml:Curve gml:id=\"C\""
                    + srs
                    + "><gml:segments><gml:LineStringSegment><gml:posList>50 8</gml:posList>"
                    + "</gml:LineStringSegment></gml:segments></gml:Curve>"),
            new Case(
                "CRS_MISSING",
                "<gml:LineString gml:id=\"G\"><gml:posList>50 8 50.1 8.1</gml:posList>"
                    + "</gml:LineString>"),
            new Case("CRS_UNSUPPORTED", lineString("50 8 50.1 8.1", "EPSG:4258")),
            new Case(
                "CRS_UNSUPPORTED",
                "<gml:LineString gml:id=\"G\" srsName=\"EPSG:4258\" srsDimension=\"2\">"
                    + "<gml:posList>50 8 50.1 8.1</gml:posList></gml:LineString>"));
    for (Case c : cases) {
      String property =
          c.centreline().isEmpty()
              ? "<net:fictitious>false</net:fictitious>"
              : c.centreline().equals("<!-- by reference -->")
                  ? "<net:centrelineGeometry xlink:href=\"#G\"/>"
                  : "<net:centrelineGeometry>" + c.centreline() + "</net:centrelineGeometry>";
      Run run =
          run(
              gml(
                  "<tn-ro:RoadLink gml:id=\"L_1\">"
                      + property
                      + "<net:startNode xlink:href=\"#N_1\"/><net:endNode xlink:href=\"#N_2\"/>"
                      + "</tn-ro:RoadLink>",
                  node(1, "50.0 8.0"),
                  node(2, "50.1 8.1")));
      assertThat(run.codes()).as(c.centreline()).containsExactly(c.code(), c.code());
      assertThat(string(member(occurrence(run, 0), "geometry"))).isEqualTo("link");
    }
  }

  @Test
  void aLatitudeOutOfRangeConcernsOnlyTheEndJudgedThere() throws Exception {
    Run run = oneLink(lineString("90.5 8.0 50.1 8.1", ETRS89));
    assertThat(run.codes()).containsExactly("GEOMETRY_INVALID");
    assertThat(run.messages().get(0)).startsWith("tn-ro:RoadLink start (net:startNode)");
  }

  @Test
  void nodeGeometryProblemsAreNamedForTheNode() throws Exception {
    String srs = " srsName=\"" + ETRS89 + "\"";
    record Case(String code, String nodeGeometry) {}
    List<Case> cases =
        List.of(
            new Case(
                "GEOMETRY_INVALID",
                "<gml:Point gml:id=\"P\""
                    + srs
                    + "><gml:pos>50 8</gml:pos><gml:pos>50 8</gml:pos>"
                    + "</gml:Point>"),
            new Case("GEOMETRY_INVALID", "<gml:Point gml:id=\"P\"" + srs + "/>"),
            new Case(
                "GEOMETRY_UNSUPPORTED",
                "<gml:Point gml:id=\"P\""
                    + srs
                    + "><gml:coordinates>50,8</gml:coordinates>"
                    + "</gml:Point>"),
            new Case("GEOMETRY_UNSUPPORTED", lineString("50 8 50 8", ETRS89)),
            new Case("CRS_UNSUPPORTED", point("50 8", "urn:ogc:def:crs:EPSG::31467")));
    for (Case c : cases) {
      Run run =
          run(
              gml(
                  link("L_1", "50.0 8.0 50.1 8.1", 1, 2),
                  nodeWith("N_1", c.nodeGeometry()),
                  node(2, "50.1 8.1")));
      assertThat(run.codes()).as(c.nodeGeometry()).containsExactly(c.code());
      assertThat(string(member(occurrence(run, 0), "geometry"))).isEqualTo("node");
      assertThat(string(member(occurrence(run, 0), "node"))).isEqualTo("#N_1");
    }
    Run missing =
        run(
            gml(
                link("L_1", "50.0 8.0 50.1 8.1", 1, 2),
                "<tn-ro:RoadNode gml:id=\"N_1\"><net:geometry xsi:nil=\"true\"/></tn-ro:RoadNode>",
                "<tn-ro:RoadNode gml:id=\"N_2\"><net:geometry xlink:href=\"#P\"/></tn-ro:RoadNode>"));
    assertThat(missing.codes()).containsExactly("GEOMETRY_MISSING", "GEOMETRY_BY_REFERENCE");
    Run range =
        run(gml(link("L_1", "50.0 8.0 50.1 8.1", 1, 2), node(1, "50 181"), node(2, "50.1 8.1")));
    assertThat(range.codes()).containsExactly("GEOMETRY_INVALID");
  }

  // ---- CRS --------------------------------------------------------------------------------

  @Test
  void bothSrsNameFormsOfOneCodeAreTheSameCrs() throws Exception {
    Run mixed =
        run(
            gml(
                link(
                    "L_1",
                    lineString("50.0 8.0 50.1 8.1", "urn:ogc:def:crs:EPSG::4258"),
                    "#N_1",
                    "#N_2"),
                node(1, "50.0 8.0"),
                node(2, "50.1 8.1", "urn:ogc:def:crs:EPSG:9.9:4258")));
    assertThat(mixed.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(mixed.limitations()).isEmpty();
  }

  @Test
  void heightsAreIgnoredButCrssAreNeverEquated() throws Exception {
    String etrs3d = "http://www.opengis.net/def/crs/EPSG/0/4937";
    Run run =
        run(
            gml(
                link("L_1", lineString("50.0 8.0 100 50.1 8.1 250", etrs3d), "#N_1", "#N_2"),
                node(1, "50.0 8.0 0", etrs3d),
                node(2, "50.1 8.1")));
    assertThat(run.codes()).containsExactly("CRS_MISMATCH");
    assertThat(run.count("endsAssessed")).isEqualTo(1);
    Run dimension =
        run(
            gml(
                link(
                    "L_1",
                    "<gml:LineString gml:id=\"G\" srsName=\""
                        + ETRS89
                        + "\" srsDimension=\"3\"><gml:posList>50.0 8.0 1 50.1 8.1 2</gml:posList>"
                        + "</gml:LineString>",
                    "#N_1",
                    "#N_2"),
                node(1, "50.0 8.0"),
                node(2, "50.1 8.1")));
    assertThat(dimension.outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void projectedCrssUsePlanarDistancesAndOnlyListedOnesCount() throws Exception {
    String gk = "urn:ogc:def:crs:EPSG::31467";
    String network =
        gml(
            link("L_1", lineString("3450000 5540000 3457000 5551000", gk), "#N_1", "#N_2"),
            node(1, "3450000 5540000", gk),
            node(2, "3457000 5551000.6", gk));
    Run unlisted = run(network);
    assertThat(unlisted.limitations()).containsExactly("NO_ASSESSABLE_LINK");
    assertThat(unlisted.codes()).containsExactly("CRS_UNSUPPORTED", "CRS_UNSUPPORTED");
    Run listed =
        Runs.setup()
            .file("network.gml", network)
            .parameter("\"projectedCrs\": [\"http://www.opengis.net/def/crs/EPSG/0/31467\"]")
            .run(tmp);
    assertThat(listed.codes()).containsExactly("ENDPOINT_BEYOND_TOLERANCE");
    assertThat(text(member(occurrence(listed, 0), "distance"))).isEqualTo("0.600");
    assertThat(listed.evidence())
        .contains("\"projectedCrs\": [\n      \"http://www.opengis.net/def/crs/EPSG/0/31467\"");
  }

  @Test
  void aBuiltInGeographicCrsInProjectedCrsIsAParameterError() throws Exception {
    Run run =
        Runs.setup()
            .file("network.gml", VALID)
            .parameter(
                "\"projectedCrs\": [\"http://www.opengis.net/def/crs/EPSG/0/25832\", \""
                    + "urn:ogc:def:crs:EPSG::4326\"]")
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(run.limitations()).containsExactly("CHECK_PARAMETERS_INVALID");
    assertThat(run.evidence()).contains("\"projectedCrs\": 1");
  }

  // ---- outcome precedence -------------------------------------------------------------------

  @Test
  void anInvalidIdentifierRuleOrConfigurationStopsBeforeReading() throws Exception {
    Run rule =
        Runs.setup()
            .file("network.gml", VALID)
            .parameter(
                "\"identifierRules\": [{\"property\": "
                    + Runs.name(Runs.NET, "inspireId")
                    + ", \"parts\": ["
                    + Runs.name(Runs.BASE, "localId")
                    + "], \"template\": \"{nothing}\"}]")
            .run(tmp);
    assertThat(rule.limitations()).containsExactly("CHECK_PARAMETERS_INVALID");
    assertThat(rule.evidence()).contains("\"identifierRule\": 0").contains("\"links\": 0");
    Run configuration =
        Runs.setup().file("network.gml", VALID).configuration("{\"maxErrorGroups\": 0}").run(tmp);
    assertThat(configuration.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(configuration.limitations()).containsExactly("CHECK_CONFIGURATION_INVALID");
    assertThat(configuration.evidence()).contains("\"member\": \"maxErrorGroups\"");
  }

  @Test
  void aFileNotReadCompletelyIsInconclusiveUnlessSomethingFailed() throws Exception {
    String broken = gml(node(2, "50.1 8.1"), node(3, "50.2 8.2")).replace("</wfs:Feature", "<");
    Run run =
        Runs.setup()
            .file("a-links.gml", gml(link("L_1", "50.0 8.0 50.1 8.1", 1, 2)))
            .file("b-nodes.gml", broken)
            .parameter("\"fragmentScope\": \"snapshot\"")
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.limitations()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(run.codes()).containsExactly("NODE_NOT_RESOLVED", "XML_NOT_WELL_FORMED");
    assertThat(string(member(run.groups().get(1), "kind"))).isEqualTo("readingProblem");
    assertThat(run.evidence()).contains("\"outcome\": \"INCOMPLETE\"");

    // EC-7: a node in the part of the file that was read is judged normally
    Run failed =
        Runs.setup()
            .file("a-links.gml", gml(link("L_1", "50.0 8.0 50.2 8.2", 1, 2)))
            .file("b-nodes.gml", broken.replace("N_3", "N_1"))
            .parameter("\"fragmentScope\": \"snapshot\"")
            .run(tmp);
    assertThat(failed.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(failed.codes()).contains("ENDPOINT_BEYOND_TOLERANCE");
  }

  @Test
  void aLinkInAFileThatStopsIsJudgedWithWhatWasRead() throws Exception {
    String text =
        gml(link("L_1", "50.0 8.0 50.1 8.1", 1, 2), node(1, "50.0 8.0"), node(2, "50.1 8.1"));
    String cut = text.substring(0, text.indexOf("<net:endNode")) + "<net:endNode <<";
    Run run = run(cut);
    assertThat(run.limitations()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(run.count("links")).isEqualTo(1);
    assertThat(run.notAssessable("NODE_MISSING")).isEqualTo(1);
    assertThat(run.notAssessable("NODE_NOT_RESOLVED")).isEqualTo(1);
  }

  // ---- evidence -----------------------------------------------------------------------------

  @Test
  void theHistogramCountsEveryAssessedEndWhateverTheCaps() throws Exception {
    double[] offsets = {0, 0.005, 0.05, 0.5, 5, 50, 500};
    String[] parts = new String[offsets.length * 3];
    for (int i = 0; i < offsets.length; i++) {
      double y = 5540000 + i * 10000;
      String from = "500000 " + y;
      String to = "500100 " + y;
      parts[3 * i] = link("L_" + i, lineString(from + " " + to, UTM32N), "#A_" + i, "#B_" + i);
      parts[3 * i + 1] = nodeWith("A_" + i, point(from, UTM32N));
      parts[3 * i + 2] = nodeWith("B_" + i, point("500100 " + (y + offsets[i]), UTM32N));
    }
    Run run =
        Runs.setup()
            .file("network.gml", gml(parts))
            .tolerance("0.0001")
            .configuration("{\"maxErrorGroups\": 1, \"maxOccurrencesPerGroup\": 2}")
            .run(tmp);
    assertThat(run.histogram()).containsExactly(8L, 1L, 1L, 1L, 1L, 1L, 1L);
    assertThat(run.count("beyond")).isEqualTo(6);
    assertThat(run.groups()).hasSize(1);
    assertThat(Runs.number(member(run.groups().get(0), "count"))).isEqualTo(6);
    assertThat(run.occurrences(0)).hasSize(2);
    assertThat(run.total("groupsOmitted")).isZero();
    assertThat(run.evidence()).contains("\"truncated\": true");
    assertThat(run.evidence()).contains("\"value\": \"0.0001\"");
  }

  @Test
  void groupsBeyondTheCapAreCounted() throws Exception {
    Run run =
        Runs.setup()
            .file("network.gml", gml(link("L_1", "50.0 8.0 50.1 8.1", 1, 2)))
            .configuration("{\"maxErrorGroups\": 1}")
            .run(tmp);
    assertThat(run.groups()).hasSize(1);
    assertThat(run.total("groupsOmitted")).isEqualTo(1);
  }

  @Test
  void aVeryLongPositionIsMasked() throws Exception {
    String digits = "1".repeat(300);
    Run run =
        run(
            gml(
                link("L_1", lineString("50.0 8.0 50.1 8.1", ETRS89), "#N_1", "#N_2"),
                node(1, "50.0 8.0"),
                node(2, "50.2 8." + digits)));
    assertThat(string(member(occurrence(run, 0), "nodePoint", "position"))).isEqualTo("{value}");
  }

  @Test
  void theEvidenceIsTheSameUnderEveryLocale() throws Exception {
    String far =
        gml(
            link("L_1", "50.0 8.0 50.1 8.1", 1, 2),
            link("L_2", "50.2 8.2 50.1 8.1", 2, 3),
            node(1, "50.0 8.0"),
            node(2, "50.1000053941 8.1"),
            node(3, "50.2 8.2"));
    Locale before = Locale.getDefault();
    try {
      Locale.setDefault(Locale.US);
      String us = run(far).evidence();
      Locale.setDefault(Locale.GERMANY);
      String de = run(far).evidence();
      assertThat(de).isEqualTo(us).contains("\"distance\": 0.600");
    } finally {
      Locale.setDefault(before);
    }
  }

  @Test
  void anInterruptedRunStops() throws Exception {
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> run(VALID)).isInstanceOf(InterruptedException.class);
    } finally {
      Thread.interrupted();
    }
  }
}
