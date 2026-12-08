package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessment;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Snapshot;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Statement;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.ExecutionStatus;
import org.openfitnessframework.off.core.value.TypedValue;
import org.openfitnessframework.off.engine.registry.RegisteredCheck;

/**
 * PROJ-6 through the real engine with the packaged JAR and the vendored TN codelist snapshots
 * (AC-4, AC-21, AC-24). The main classes are not on this class path, so every id is a literal.
 */
class CodelistConformanceIT {

  private static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/codelist-conformance";
  private static final String TN_RO = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";
  private static final String TN = "http://inspire.ec.europa.eu/schemas/tn/4.0";
  private static final String DATE = "2026-12-08";
  private static final Path ARTIFACTS = Path.of("artifacts");
  private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures", "codelist");
  private static final List<String> TN_CODELISTS =
      List.of(
          "FormOfWayValue",
          "FormOfRoadNodeValue",
          "RoadSurfaceCategoryValue",
          "LinkDirectionValue",
          "AccessRestrictionValue",
          "RoadServiceTypeValue",
          "ServiceFacilityValue",
          "RoadPartValue",
          "AreaConditionValue",
          "RestrictionTypeValue",
          "ConditionOfFacilityValue");

  private static EngineHarness harness;

  @BeforeAll
  static void load() {
    harness = EngineHarness.forPackagedJar();
  }

  @AfterAll
  static void close() {
    harness.close();
  }

  private static String ref(String name) {
    try {
      byte[] bytes =
          Files.readAllBytes(
              ARTIFACTS.resolve("inspire-codelist-" + name + "-" + DATE + ".en.json"));
      return "{\"id\": \"https://open-fitness-framework.org/artifacts/inspire-codelists/"
          + name
          + "/"
          + DATE
          + "\", \"digest\": {\"algorithm\": \"sha-256\", \"value\": \""
          + Digests.sha256(bytes).value()
          + "\"}}";
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static String name(String namespace, String local) {
    return "{\"namespace\": \"" + namespace + "\", \"localName\": \"" + local + "\"}";
  }

  private static String binding(String namespace, String local, String codelist, String extra) {
    return "{\"property\": "
        + name(namespace, local)
        + ", \"codelist\": "
        + ref(codelist)
        + extra
        + "}";
  }

  /** The five bindings of AC-24. */
  private static String fiveBindings(String surfaceExtra) {
    return "{\"bindings\": ["
        + binding(TN_RO, "formOfWay", "FormOfWayValue", "")
        + ", "
        + binding(TN_RO, "formOfRoadNode", "FormOfRoadNodeValue", "")
        + ", "
        + binding(TN_RO, "surfaceCategory", "RoadSurfaceCategoryValue", surfaceExtra)
        + ", "
        + binding(TN, "direction", "LinkDirectionValue", "")
        + ", "
        + binding(TN, "restriction", "AccessRestrictionValue", "")
        + "]}";
  }

  private static RecordResult assess(Snapshot snapshot, String parameters) {
    return assess(snapshot, parameters, ARTIFACTS);
  }

  private static RecordResult assess(Snapshot snapshot, String parameters, Path artifacts) {
    return harness
        .assess(
            Assessment.of(
                    snapshot, Statement.of(PinnedDefinitions.CODELIST_CONFORMANCE_1_0, parameters))
                .withArtifactDirectory(artifacts))
        .record(0);
  }

  private static Snapshot fixture(String name) {
    return Snapshot.file(FIXTURES.resolve(name).resolve("road-network.gml"));
  }

  private static String value(RecordResult record) {
    TypedValue v = record.value();
    return v == null ? "" : v.value();
  }

  private static String detail(RecordResult record, String name) {
    return ((JsonString)
            Objects.requireNonNull(Objects.requireNonNull(record.details()).members().get(name)))
        .value();
  }

  private static String evidence(RecordResult record) {
    assertThat(record.evidence()).hasSize(1);
    EngineHarness.Evidence e = record.evidence().get(0);
    assertThat(e.mediaType()).isEqualTo("application/json");
    assertThat(e.role()).isEqualTo(EvidenceRole.LOG);
    return e.text();
  }

  @Test
  void theCheckIsRegisteredNextToTheSchemaConformityCheck() {
    assertThat(harness.registry().checks())
        .extracting(RegisteredCheck::id)
        .contains(CHECK_ID, "https://open-fitness-framework.org/ofe/checks/xml-schema-conformity");
  }

  @Test
  void allValidCodesGiveOne() {
    RecordResult record = assess(fixture("valid"), fiveBindings(""));
    assertThat(record.status()).isEqualTo(ExecutionStatus.COMPLETED);
    assertThat(value(record)).isEqualTo("1");
    assertThat(detail(record, "countedValues")).isEqualTo("10");
    assertThat(detail(record, "validValues")).isEqualTo("10");
    assertThat(evidence(record)).contains("\"groups\": 0,");
  }

  @Test
  void oneMisspelledFormOfWayAmongTenGivesPointNineAndOneUnmaskedGroup() {
    RecordResult record = assess(fixture("misspelled"), fiveBindings(""));
    assertThat(value(record)).isEqualTo("0.9");
    assertThat(evidence(record))
        .contains("\"groups\": 1,")
        .contains(
            "'http://inspire.ec.europa.eu/codelist/FormOfWayValue/slipRaod' is not in codelist"
                + " 'http://inspire.ec.europa.eu/codelist/FormOfWayValue'")
        .contains("\"path\": \"tn-ro:FormOfWay[@gml:id='FormOfWay_3']/tn-ro:formOfWay\"");
  }

  @Test
  void aVoidSurfaceCategoryIsExcludedByDefaultAndLowersTheValueWhenInvalid() {
    RecordResult excluded = assess(fixture("void"), fiveBindings(""));
    assertThat(value(excluded)).isEqualTo("1");
    assertThat(detail(excluded, "countedValues")).isEqualTo("9");
    assertThat(evidence(excluded))
        .contains("\"code\": \"CODE_VOID\"")
        .contains("The value is void with nilReason 'unknown'");
    RecordResult invalid = assess(fixture("void"), fiveBindings(", \"voidValues\": \"invalid\""));
    assertThat(value(invalid)).isEqualTo("0.9");
    assertThat(new java.math.BigDecimal(value(invalid)))
        .isLessThan(new java.math.BigDecimal(value(excluded)));
  }

  @Test
  void aFormOfWayCodeFromAnotherListIsNotInCodelist() {
    RecordResult record = assess(fixture("wrong-list"), fiveBindings(""));
    assertThat(value(record)).isEqualTo("0.9");
    assertThat(evidence(record))
        .contains("\"code\": \"CODE_NOT_IN_CODELIST\"")
        .contains("'http://inspire.ec.europa.eu/codelist/RoadSurfaceCategoryValue/paved'");
  }

  @Test
  void aBindingToAFeatureTypeThatDoesNotOccurIsInapplicable() {
    RecordResult record =
        assess(
            fixture("valid"),
            "{\"bindings\": ["
                + binding(
                    TN,
                    "direction",
                    "LinkDirectionValue",
                    ", \"featureTypes\": [" + name(TN_RO, "SpeedLimit") + "]")
                + "]}");
    assertThat(record.status()).isEqualTo(ExecutionStatus.INAPPLICABLE);
    assertThat(record.value()).isNull();
    assertThat(record.limitations()).isEmpty();
    assertThat(evidence(record)).contains("\"boundProperties\": 0");
  }

  @Test
  void anArtifactDirectoryWithoutTheSnapshotIsAnErrorWithCodelistUnavailable(@TempDir Path none)
      throws Exception {
    Files.writeString(
        none.resolve("artifacts.json"), "{\"artifacts\": []}", StandardCharsets.UTF_8);
    RecordResult record = assess(fixture("valid"), fiveBindings(""), none);
    assertThat(record.status()).isEqualTo(ExecutionStatus.ERROR);
    assertThat(record.value()).isNull();
    assertThat(record.limitationCodes()).containsExactly("CODELIST_UNAVAILABLE");
    assertThat(evidence(record)).contains("\"code\": \"CODELIST_UNAVAILABLE\"");
  }

  @Test
  void aMalformedFileIsInconclusiveWithFileNotAssessable() {
    RecordResult record =
        assess(
            Snapshot.directory(FIXTURES.resolve("malformed"), "broken.gml", "road-network.gml"),
            fiveBindings(""));
    assertThat(record.status()).isEqualTo(ExecutionStatus.INCONCLUSIVE);
    assertThat(record.value()).isNull();
    assertThat(record.limitationCodes()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(evidence(record))
        .contains("\"code\": \"XML_NOT_WELL_FORMED\"")
        .contains("\"outcome\": \"INCOMPLETE\"");
  }

  @Test
  void everyVendoredSnapshotResolvesAndReads() {
    for (String name : TN_CODELISTS) {
      RecordResult record =
          assess(
              fixture("valid"), "{\"bindings\": [" + binding(TN_RO, "formOfWay", name, "") + "]}");
      assertThat(record.status()).as(name).isEqualTo(ExecutionStatus.COMPLETED);
      assertThat(record.limitations()).as(name).isEmpty();
    }
  }

  @Test
  void theCheckConfigurationReachesTheCheck() {
    RecordResult invalid =
        harness
            .assess(
                Assessment.of(
                        fixture("valid"),
                        Statement.of(PinnedDefinitions.CODELIST_CONFORMANCE_1_0, fiveBindings("")))
                    .withArtifactDirectory(ARTIFACTS)
                    .withCheckConfiguration(CHECK_ID, "{\"maxErrorGroups\": 0}"))
            .record(0);
    assertThat(invalid.status()).isEqualTo(ExecutionStatus.ERROR);
    assertThat(invalid.limitationCodes()).containsExactly("CHECK_CONFIGURATION_INVALID");
  }
}
