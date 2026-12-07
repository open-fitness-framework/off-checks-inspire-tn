package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessment;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Snapshot;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Statement;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.engine.registry.RegisteredCheck;

/**
 * PROJ-5 through the real engine with the packaged JAR (AC-3, AC-13, AC-23, AC-24, AC-27, EC-10).
 * The main classes are not on this class path, so every id is a literal.
 */
class XmlSchemaConformityIT {

  private static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/xml-schema-conformity";
  private static final String BUNDLE_ID =
      "https://open-fitness-framework.org/artifacts/inspire-tn-ro-4.0-schemas/2026-12-07";
  private static final String BUNDLE_SHA_256 =
      "a30c047b8de3baaad29c2e644e15b6cc0becb720e0238d3af0bd2cd5d408e582";
  private static final Path ARTIFACTS = Path.of("artifacts");
  private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures", "schema");
  private static final String PARAMETERS =
      "{\"schema\": {\"id\": \""
          + BUNDLE_ID
          + "\", \"digest\": {\"algorithm\": \"sha-256\", \"value\": \""
          + BUNDLE_SHA_256
          + "\"}}, \"entrySchemas\": ["
          + "\"https://inspire.ec.europa.eu/schemas/tn-ro/4.0/RoadTransportNetwork.xsd\","
          + " \"http://schemas.opengis.net/wfs/2.0/wfs.xsd\"]}";

  private static EngineHarness harness;

  @BeforeAll
  static void load() {
    harness = EngineHarness.forPackagedJar();
  }

  @AfterAll
  static void close() {
    harness.close();
  }

  private static Statement statement() {
    return Statement.of(PinnedDefinitions.XML_SCHEMA_CONFORMITY_1_0, PARAMETERS);
  }

  private static RecordResult assess(Snapshot snapshot) {
    return harness
        .assess(Assessment.of(snapshot, statement()).withArtifactDirectory(ARTIFACTS))
        .record(0);
  }

  private static String evidence(RecordResult record) {
    assertThat(record.evidence()).hasSize(1);
    EngineHarness.Evidence e = record.evidence().get(0);
    assertThat(e.mediaType()).isEqualTo("application/json");
    assertThat(e.role()).isEqualTo(EvidenceRole.LOG);
    return e.text();
  }

  @Test
  void theCheckIsRegisteredFromThePackagedJar() {
    assertThat(harness.registry().checks()).extracting(RegisteredCheck::id).contains(CHECK_ID);
  }

  @Test
  void aValidSingleFilePassesWithTheBundleFromTheArtifactDirectory() {
    RecordResult record = assess(Snapshot.file(FIXTURES.resolve("valid/road-network.gml")));
    assertThat(record.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(evidence(record))
        .contains("\"errors\": 0")
        .contains("\"warnings\": 0")
        .contains(BUNDLE_SHA_256);
  }

  @Test
  void theSameDataSplitOverSeveralFilesPasses() {
    RecordResult record =
        assess(Snapshot.directory(FIXTURES.resolve("split"), "road-links.gml", "road-nodes.gml"));
    assertThat(record.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(evidence(record)).contains("\"valid\": 2");
  }

  @Test
  void aFileWithOneSchemaErrorFailsWithExactlyThatGroup() {
    RecordResult record =
        assess(Snapshot.directory(FIXTURES.resolve("one-error"), "road-network.gml"));
    assertThat(record.outcome()).isEqualTo(Outcome.FAILED);
    String evidence = evidence(record);
    assertThat(evidence)
        .contains("\"groups\": 1,")
        .contains("\"constraint\": \"cvc-complex-type.2.4.a\"")
        .contains("\"path\": \"tn-ro:RoadLink[@gml:id='RoadLink_1']/net:endNode\"");
  }

  @Test
  void aFileWithADoctypeIsCantTellWithFileNotAssessable() {
    RecordResult record =
        assess(Snapshot.directory(FIXTURES.resolve("doctype"), "road-network.gml"));
    assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(record.reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(record.limitationCodes()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(evidence(record)).contains("\"constraint\": \"DTD_NOT_ALLOWED\"");
  }

  /**
   * AC-27 asks for {@code earl:inapplicable} on an empty directory, but off-engine 0.1.0 refuses an
   * order whose snapshot has no file ({@code EMPTY_SNAPSHOT}) before any check runs. The check's
   * own rule (no files: inapplicable) is tested directly in {@code ValidationTest}.
   */
  @Test
  void theEngineRefusesAnEmptyDirectoryBeforeTheCheckRuns(@TempDir Path empty) {
    assertThatThrownBy(() -> assess(Snapshot.directory(empty)))
        .hasMessageContaining("EMPTY_SNAPSHOT");
  }

  @Test
  void anArtifactDirectoryWithoutTheBundleIsCantTellWithBundleUnavailable(@TempDir Path none)
      throws Exception {
    Files.writeString(
        none.resolve("artifacts.json"), "{\"artifacts\": []}", StandardCharsets.UTF_8);
    RecordResult record =
        harness
            .assess(
                Assessment.of(
                        Snapshot.file(FIXTURES.resolve("valid/road-network.gml")), statement())
                    .withArtifactDirectory(none))
            .record(0);
    assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(record.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(record.limitationCodes()).containsExactly("SCHEMA_BUNDLE_UNAVAILABLE");
    assertThat(evidence(record)).contains("\"code\": \"SCHEMA_BUNDLE_UNAVAILABLE\"");
  }

  @Test
  void theCheckConfigurationReachesTheCheck() {
    RecordResult capped =
        harness
            .assess(
                Assessment.of(
                        Snapshot.directory(FIXTURES.resolve("one-error"), "road-network.gml"),
                        statement())
                    .withArtifactDirectory(ARTIFACTS)
                    .withCheckConfiguration(CHECK_ID, "{\"maxOccurrencesPerGroup\": 1}"))
            .record(0);
    assertThat(capped.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(evidence(capped)).contains("\"maxOccurrencesPerGroup\": 1");

    RecordResult invalid =
        harness
            .assess(
                Assessment.of(
                        Snapshot.directory(FIXTURES.resolve("one-error"), "road-network.gml"),
                        statement())
                    .withArtifactDirectory(ARTIFACTS)
                    .withCheckConfiguration(CHECK_ID, "{\"maxErrorGroups\": 0}"))
            .record(0);
    assertThat(invalid.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(invalid.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(invalid.limitationCodes()).containsExactly("CHECK_CONFIGURATION_INVALID");
    assertThat(evidence(invalid)).contains("\"member\": \"maxErrorGroups\"");
  }

  @Test
  void theDeadlineStopsTheValidationOfALargeFile(@TempDir Path dir) throws Exception {
    String valid = Files.readString(FIXTURES.resolve("valid/road-network.gml"));
    int start = valid.indexOf("  <wfs:member>");
    int end = valid.lastIndexOf("</wfs:FeatureCollection>");
    String members = valid.substring(start, end);
    Path big = dir.resolve("big.gml");
    try (BufferedWriter w = Files.newBufferedWriter(big, StandardCharsets.UTF_8)) {
      w.write(valid.substring(0, start));
      for (int i = 0; i < 40_000; i++) {
        w.write(members.replace("_1", "_1x" + i).replace("_2", "_2x" + i));
      }
      w.write(valid.substring(end));
    }
    RecordResult record =
        harness
            .assess(
                Assessment.of(Snapshot.file(big), statement())
                    .withArtifactDirectory(ARTIFACTS)
                    .withCheckTimeout(Duration.ofSeconds(1)))
            .record(0);
    assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(record.limitationCodes()).containsExactly("CHECK_TIMEOUT");
  }
}
