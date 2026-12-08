package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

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
 * PROJ-7 through the real engine with the packaged JAR and the synthetic TN Road fixtures (AC-4,
 * AC-21). The main classes are not on this class path, so every id is a literal.
 */
class XmlReferenceResolutionIT {

  private static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/xml-reference-resolution";
  private static final String TN_RO = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";
  private static final String NET = "http://inspire.ec.europa.eu/schemas/net/4.0";
  private static final String BASE = "http://inspire.ec.europa.eu/schemas/base/3.3";
  private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures", "reference");

  private static EngineHarness harness;

  @BeforeAll
  static void load() {
    harness = EngineHarness.forPackagedJar();
  }

  @AfterAll
  static void close() {
    harness.close();
  }

  private static String name(String namespace, String local) {
    return "{\"namespace\": \"" + namespace + "\", \"localName\": \"" + local + "\"}";
  }

  /** The three entries of AC-21. */
  private static String parameters(String... extra) {
    StringBuilder sb =
        new StringBuilder("{\"properties\": [")
            .append("{\"property\": ")
            .append(name(NET, "startNode"))
            .append(", \"targetTypes\": [")
            .append(name(TN_RO, "RoadNode"))
            .append("]}, {\"property\": ")
            .append(name(NET, "endNode"))
            .append(", \"targetTypes\": [")
            .append(name(TN_RO, "RoadNode"))
            .append("]}, {\"property\": ")
            .append(name(NET, "element"))
            .append(", \"targetTypes\": [")
            .append(name(TN_RO, "RoadLink"))
            .append(", ")
            .append(name(TN_RO, "RoadNode"))
            .append("]}]");
    for (String e : extra) {
      sb.append(", ").append(e);
    }
    return sb.append('}').toString();
  }

  private static final String SNAPSHOT_SCOPE = "\"fragmentScope\": \"snapshot\"";
  private static final String PREFIX =
      "\"internalUriPrefixes\": [\"https://data.example.org/tn/\"]";
  private static final String RULE =
      "\"identifierRules\": [{\"property\": "
          + name(NET, "inspireId")
          + ", \"parts\": ["
          + name(BASE, "namespace")
          + ", "
          + name(BASE, "localId")
          + "], \"template\": \"{namespace}/{localId}\"}]";

  private static RecordResult assess(Snapshot snapshot, String parameters) {
    return harness
        .assess(
            Assessment.of(
                snapshot, Statement.of(PinnedDefinitions.XML_REFERENCE_RESOLUTION_1_0, parameters)))
        .record(0);
  }

  private static Snapshot single(String name) {
    return Snapshot.file(FIXTURES.resolve(name).resolve("road-network.gml"));
  }

  private static Snapshot split(String name) {
    return Snapshot.directory(FIXTURES.resolve(name), "road-links.gml", "road-nodes.gml");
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
            "https://open-fitness-framework.org/ofe/checks/codelist-conformance");
  }

  @Test
  void theValidSingleFileFixturePasses() {
    RecordResult record = assess(single("valid"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(evidence(record)).contains("\"checked\": 6,").contains("\"groups\": 0,");
  }

  @Test
  void aStartNodeToAMissingNodeFailsWithOneGroupListingTheTarget() {
    RecordResult record = assess(single("missing-node"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(record))
        .contains("\"groups\": 1,")
        .contains("\"code\": \"TARGET_NOT_FOUND\"")
        .contains("\"message\": \"net:startNode: target not found\"")
        .contains("\"target\": \"#RoadNode_9\"")
        .contains("\"path\": \"tn-ro:RoadLink[@gml:id='RoadLink_2']/net:startNode\"");
  }

  @Test
  void anEndNodeToARoadLinkFailsWithWrongTargetType() {
    RecordResult record = assess(single("wrong-type"), parameters());
    assertThat(record.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(record))
        .contains("\"code\": \"WRONG_TARGET_TYPE\"")
        .contains("net:endNode: target is a tn-ro:RoadLink, expected tn-ro:RoadNode");
  }

  @Test
  void splitDataFailsWithFileScopeAndPassesWithSnapshotScope() {
    RecordResult file = assess(split("split"), parameters());
    assertThat(file.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(file)).contains("\"code\": \"TARGET_NOT_FOUND\"");
    RecordResult snapshot = assess(split("split"), parameters(SNAPSHOT_SCOPE));
    assertThat(snapshot.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(evidence(snapshot)).contains("\"fragmentScope\": \"snapshot\"");
  }

  @Test
  void uriReferencesResolveByIdentifierRuleAndAreExternalWithoutPrefixes() {
    RecordResult internal = assess(split("split-uri"), parameters(PREFIX, RULE));
    assertThat(internal.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(evidence(internal)).contains("\"resolved\": 6,");

    RecordResult misspelled = assess(split("split-uri-misspelled"), parameters(PREFIX, RULE));
    assertThat(misspelled.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(misspelled))
        .contains("\"code\": \"TARGET_NOT_FOUND\"")
        .contains("\"target\": \"https://data.example.org/tn/RoadNod_2\"");

    RecordResult external = assess(split("split-uri"), parameters(RULE));
    assertThat(external.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(evidence(external))
        .contains("\"external\": 6,")
        .contains("\"resolved\": 0,")
        .contains("\"ABSOLUTE\": 2");
  }

  @Test
  void aPropertyThatDoesNotOccurIsInapplicable() {
    RecordResult record =
        assess(
            single("valid"),
            "{\"properties\": [{\"property\": " + name(NET, "connectedNode") + "}]}");
    assertThat(record.outcome()).isEqualTo(Outcome.INAPPLICABLE);
    assertThat(record.limitations()).isEmpty();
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
  void theCheckConfigurationReachesTheCheck() {
    RecordResult invalid =
        harness
            .assess(
                Assessment.of(
                        single("valid"),
                        Statement.of(PinnedDefinitions.XML_REFERENCE_RESOLUTION_1_0, parameters()))
                    .withCheckConfiguration(CHECK_ID, "{\"maxErrorGroups\": 0}"))
            .record(0);
    assertThat(invalid.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(invalid.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(invalid.limitationCodes()).containsExactly("CHECK_CONFIGURATION_INVALID");
  }
}
