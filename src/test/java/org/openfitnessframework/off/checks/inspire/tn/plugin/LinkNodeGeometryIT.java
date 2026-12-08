package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessment;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Snapshot;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Statement;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.engine.registry.RegisteredCheck;

/**
 * PROJ-8 through the real engine with the packaged JAR and the synthetic TN Road fixtures (AC-4,
 * AC-18): road links and road nodes, a tolerance of 0.5 m. The main classes are not on this class
 * path, so every id is a literal.
 */
class LinkNodeGeometryIT {

  private static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/inspire-tn/link-node-geometry";
  private static final String TN_RO = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";
  private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures");

  private static EngineHarness harness;

  @BeforeAll
  static void load() {
    harness = EngineHarness.forPackagedJar();
  }

  @AfterAll
  static void close() {
    harness.close();
  }

  private static String parameters(String... extra) {
    StringBuilder sb =
        new StringBuilder("{\"linkTypes\": [{\"namespace\": \"")
            .append(TN_RO)
            .append("\", \"localName\": \"RoadLink\"}], \"nodeTypes\": [{\"namespace\": \"")
            .append(TN_RO)
            .append("\", \"localName\": \"RoadNode\"}], \"tolerance\": {\"value\": \"0.5\",")
            .append(" \"unit\": \"http://qudt.org/vocab/unit/M\"}");
    for (String e : extra) {
      sb.append(", ").append(e);
    }
    return sb.append('}').toString();
  }

  private static final String SNAPSHOT_SCOPE = "\"fragmentScope\": \"snapshot\"";

  private static RecordResult assess(Snapshot snapshot, String parameters) {
    return harness
        .assess(
            Assessment.of(
                snapshot,
                Statement.of(PinnedDefinitions.INSPIRE_TN_LINK_NODE_GEOMETRY_1_0, parameters)))
        .record(0);
  }

  private static Snapshot topology(String name) {
    return Snapshot.file(FIXTURES.resolve("topology").resolve(name).resolve("road-network.gml"));
  }

  private static Snapshot split(String name) {
    return Snapshot.directory(
        FIXTURES.resolve("reference").resolve(name), "road-links.gml", "road-nodes.gml");
  }

  private static String evidence(RecordResult record) {
    assertThat(record.evidence()).hasSize(1);
    EngineHarness.Evidence e = record.evidence().get(0);
    assertThat(e.mediaType()).isEqualTo("application/json");
    assertThat(e.role()).isEqualTo(EvidenceRole.LOG);
    return e.text();
  }

  @Test
  void theCheckIsRegisteredNextToTheOtherChecks() {
    assertThat(harness.registry().checks())
        .extracting(RegisteredCheck::id)
        .contains(
            CHECK_ID,
            "https://open-fitness-framework.org/ofe/checks/xml-schema-conformity",
            "https://open-fitness-framework.org/ofe/checks/codelist-conformance",
            "https://open-fitness-framework.org/ofe/checks/xml-reference-resolution");
  }

  @Test
  void theValidEtrs89FixturePasses() {
    RecordResult record =
        assess(Snapshot.file(FIXTURES.resolve("reference/valid/road-network.gml")), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(record.limitations()).isEmpty();
    assertThat(evidence(record)).contains("\"endsAssessed\": 4,").contains("\"groups\": 0,");
  }

  @Test
  void aNodeFourTenthsOfAMetreAwayPassesAndSixTenthsFails() {
    assertThat(assess(topology("near"), parameters()).outcome()).isEqualTo(Outcome.PASSED);
    RecordResult far = assess(topology("far"), parameters());
    assertThat(far.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(far))
        .contains("\"groups\": 1,")
        .contains("\"code\": \"ENDPOINT_BEYOND_TOLERANCE\"")
        .contains("\"count\": 1,")
        .contains("\"distance\": 0.600,")
        .contains("\"node\": \"#RoadNode_3\"")
        .contains("\"path\": \"tn-ro:RoadLink[@gml:id='RoadLink_2']\"")
        .contains("\"position\": \"50.2000053941 8.2\"");
  }

  @Test
  void aLinkDrawnInTheOppositeDirectionIsSwapped() {
    RecordResult record = assess(topology("swapped"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(record))
        .contains("\"code\": \"ENDS_SWAPPED\"")
        .contains("\"swappedLinks\": 1,")
        .doesNotContain("ENDPOINT_BEYOND_TOLERANCE\",");
  }

  @Test
  void theSameNetworkInUtm32nGivesTheSameOutcomesByPlanarDistance() {
    assertThat(assess(topology("utm32n"), parameters()).outcome()).isEqualTo(Outcome.PASSED);
    assertThat(assess(topology("utm32n-near"), parameters()).outcome()).isEqualTo(Outcome.PASSED);
    RecordResult far = assess(topology("utm32n-far"), parameters());
    assertThat(far.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(far)).contains("\"distance\": 0.600,");
    RecordResult swapped = assess(topology("utm32n-swapped"), parameters());
    assertThat(swapped.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(swapped)).contains("\"code\": \"ENDS_SWAPPED\"");
  }

  @Test
  void aNationalProjectedCrsPassesOnlyWhenListed() {
    RecordResult unlisted = assess(topology("national"), parameters());
    assertThat(unlisted.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(unlisted.reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(unlisted.limitationCodes()).containsExactly("NO_ASSESSABLE_LINK");
    RecordResult listed =
        assess(
            topology("national"),
            parameters("\"projectedCrs\": [\"http://www.opengis.net/def/crs/EPSG/0/31467\"]"));
    assertThat(listed.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(listed.limitations()).isEmpty();
  }

  @Test
  void aShortSrsNameIsNotAssessable() {
    RecordResult record = assess(topology("short-srs"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(record.reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(record.limitationCodes()).containsExactly("NO_ASSESSABLE_LINK");
    assertThat(evidence(record))
        .contains("\"code\": \"CRS_UNSUPPORTED\"")
        .contains("\"kind\": \"notAssessable\"");
  }

  @Test
  void oneExternalNodeReferencePassesWithALimitation() {
    RecordResult record = assess(topology("external-node"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(record.limitationCodes()).containsExactly("LINKS_NOT_ASSESSABLE");
    assertThat(evidence(record))
        .contains("\"NODE_EXTERNAL\": 1,")
        .contains("\"node\": \"https://registry.example.org/tn/RoadNode_1\"");
  }

  @Test
  void theSplitNetworkPassesWithSnapshotScope() {
    RecordResult record = assess(split("split"), parameters(SNAPSHOT_SCOPE));
    assertThat(record.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(record.limitations()).isEmpty();
    assertThat(evidence(record)).contains("\"fragmentScope\": \"snapshot\"");
  }

  @Test
  void aMalformedNodesFileIsInconclusiveNotFailed() {
    RecordResult record = assess(split("split-malformed"), parameters(SNAPSHOT_SCOPE));
    assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(record.reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(record.limitationCodes()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(evidence(record))
        .contains("\"outcome\": \"INCOMPLETE\"")
        .contains("\"code\": \"XML_NOT_WELL_FORMED\"");
  }

  @Test
  void aSnapshotWithoutLinksIsInapplicable() {
    RecordResult record = assess(topology("no-links"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.INAPPLICABLE);
    assertThat(record.limitations()).isEmpty();
  }

  @Test
  void theEngineRejectsAToleranceInAnotherUnit() {
    String kilometres =
        parameters().replace("http://qudt.org/vocab/unit/M", "http://qudt.org/vocab/unit/KiloM");
    assertThatThrownBy(() -> assess(topology("near"), kilometres))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("tolerance/unit");
  }

  @Test
  void theEngineRejectsAToleranceWrittenAsAJsonNumber() {
    String number = parameters().replace("\"value\": \"0.5\"", "\"value\": 1");
    assertThatThrownBy(() -> assess(topology("near"), number))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("tolerance/value");
    String zero = parameters().replace("\"value\": \"0.5\"", "\"value\": \"0.0\"");
    assertThatThrownBy(() -> assess(topology("near"), zero))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("tolerance/value");
  }

  @Test
  void theCheckConfigurationReachesTheCheck() {
    RecordResult invalid =
        harness
            .assess(
                Assessment.of(
                        topology("near"),
                        Statement.of(
                            PinnedDefinitions.INSPIRE_TN_LINK_NODE_GEOMETRY_1_0, parameters()))
                    .withCheckConfiguration(CHECK_ID, "{\"maxOccurrencesPerGroup\": 0}"))
            .record(0);
    assertThat(invalid.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(invalid.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(invalid.limitationCodes()).containsExactly("CHECK_CONFIGURATION_INVALID");
  }
}
