package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.plugin.PinnedDefinitions;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.canon.Jcs;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.CoverageKind;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.core.model.EvidenceConstraints;
import org.openfitnessframework.off.core.model.FitnessProfile;
import org.openfitnessframework.off.core.model.Requirement;
import org.openfitnessframework.off.core.value.ComparisonOperator;
import org.openfitnessframework.off.core.value.ValueType;

/**
 * PROJ-9 AC-1 to AC-3: the example profile is a valid OFF 0.3 {@code FitnessProfile} with the five
 * routing requirements, pins only this plug-in's definitions and the vendored artifacts, has only
 * generic evidence constraints, and cites the INSPIRE tests in its descriptions.
 */
class ExampleProfileTest {

  private static final String TN = "http://inspire.ec.europa.eu/schemas/tn/4.0";
  private static final String RO = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";
  private static final String NET = "http://inspire.ec.europa.eu/schemas/net/4.0";
  private static final String CODELISTS =
      "https://open-fitness-framework.org/artifacts/inspire-codelists/";

  private static FitnessProfile profile() {
    Validation<FitnessProfile> read = FitnessProfile.read(E2e.profileBytes());
    assertThat(read.violations()).as("off-core profile violations").isEmpty();
    return read.value();
  }

  private static Requirement requirement(String id) {
    return profile().requirements().stream()
        .filter(r -> r.id().equals(id))
        .findFirst()
        .orElseThrow();
  }

  private static Map<String, JsonValue> members(JsonValue value) {
    return ((JsonObject) value).members();
  }

  private static JsonValue member(JsonValue value, String name) {
    return Objects.requireNonNull(members(value).get(name), name);
  }

  private static List<JsonValue> elements(JsonValue value) {
    return ((JsonArray) value).elements();
  }

  private static String text(JsonValue value) {
    return ((JsonString) value).value();
  }

  private static String qname(JsonValue name) {
    return "{" + text(member(name, "namespace")) + "}" + text(member(name, "localName"));
  }

  /** The artifact index ({@code artifacts/artifacts.json}): id and digest to path. */
  private static Map<ArtifactRef, String> index() {
    JsonValue root = OffJson.parse(E2e.read(E2e.ARTIFACTS.resolve("artifacts.json"))).value();
    Map<ArtifactRef, String> index = new HashMap<>();
    for (JsonValue entry : elements(member(root, "artifacts"))) {
      ArtifactRef ref =
          new ArtifactRef(text(member(entry, "id")), Digest.read(member(entry, "digest")).value());
      String path = text(member(entry, "path"));
      assertThat(Digests.sha256(E2e.read(E2e.ARTIFACTS.resolve(path))))
          .as("digest of %s", path)
          .isEqualTo(ref.digest());
      index.put(ref, path);
    }
    return index;
  }

  /** Every ArtifactRef inside a parameter tree (an object with exactly id and digest). */
  private static void artifactRefs(JsonValue value, List<ArtifactRef> found) {
    if (value instanceof JsonObject object) {
      if (object.members().keySet().equals(java.util.Set.of("id", "digest"))) {
        found.add(ArtifactRef.read(object).value());
        return;
      }
      object.members().values().forEach(v -> artifactRefs(v, found));
    } else if (value instanceof JsonArray array) {
      array.elements().forEach(v -> artifactRefs(v, found));
    }
  }

  @Test
  void theProfileIsAValidFitnessProfileWithTheFiveRoutingRequirements() {
    FitnessProfile profile = profile();
    assertThat(profile.id()).isEqualTo(E2e.PROFILE_ID);
    assertThat(profile.purpose().description()).contains("routes").contains("national road");
    assertThat(profile.requirements()).extracting(Requirement::id).isEqualTo(E2e.REQUIREMENTS);
    assertThat(profile.requiredExtensions()).isNull();
    // The definitions accept the statements: off-core checks every requirement against them
    assertThat(Reports.definitions().checkRequirements(profile).violations()).isEmpty();
  }

  @Test
  void schemaValidUsesTheTnRoadBundleWithBothEntrySchemas() {
    Requirement r = requirement("schema-valid");
    assertThat(r.statement().definition()).isEqualTo(definition("xml-schema-conformity/1.0"));
    JsonObject p = r.statement().parameters();
    assertThat(text(member(member(p, "schema"), "id")))
        .isEqualTo(
            "https://open-fitness-framework.org/artifacts/inspire-tn-ro-4.0-schemas/2026-12-07");
    assertThat(elements(member(p, "entrySchemas")))
        .extracting(ExampleProfileTest::text)
        .containsExactly(
            "https://inspire.ec.europa.eu/schemas/tn-ro/4.0/RoadTransportNetwork.xsd",
            "http://schemas.opengis.net/wfs/2.0/wfs.xsd");
    assertPassed(r);
  }

  @Test
  void routingCodesAreStrict() {
    Requirement r = requirement("routing-codes");
    assertThat(r.statement().definition()).isEqualTo(definition("codelist-conformance/1.0"));
    List<JsonValue> bindings = elements(member(r.statement().parameters(), "bindings"));
    assertThat(bindings).hasSize(2);
    assertThat(qname(member(bindings.get(0), "property"))).isEqualTo("{" + TN + "}direction");
    assertThat(elements(member(bindings.get(0), "featureTypes")))
        .extracting(ExampleProfileTest::qname)
        .containsExactly("{" + TN + "}TrafficFlowDirection");
    assertThat(codelist(bindings.get(0))).isEqualTo("LinkDirectionValue");
    assertThat(qname(member(bindings.get(1), "property"))).isEqualTo("{" + TN + "}restriction");
    assertThat(codelist(bindings.get(1))).isEqualTo("AccessRestrictionValue");
    assertThat(r.condition().operator()).isEqualTo(ComparisonOperator.EQ);
    assertThat(r.condition().expected().value()).isEqualTo("1");
  }

  @Test
  void descriptiveCodesTolerateOnePercent() {
    Requirement r = requirement("descriptive-codes");
    assertThat(r.statement().definition()).isEqualTo(definition("codelist-conformance/1.0"));
    List<JsonValue> bindings = elements(member(r.statement().parameters(), "bindings"));
    assertThat(bindings)
        .extracting(b -> qname(member(b, "property")) + " " + codelist(b))
        .containsExactly(
            "{" + RO + "}formOfWay FormOfWayValue",
            "{" + RO + "}formOfRoadNode FormOfRoadNodeValue",
            "{" + RO + "}surfaceCategory RoadSurfaceCategoryValue");
    assertThat(r.condition().operator()).isEqualTo(ComparisonOperator.GTE);
    assertThat(r.condition().expected().value()).isEqualTo("0.99");
  }

  @Test
  void referencesResolveNodesAndElementsAcrossTheSnapshot() {
    Requirement r = requirement("references");
    assertThat(r.statement().definition()).isEqualTo(definition("xml-reference-resolution/1.0"));
    JsonObject p = r.statement().parameters();
    assertThat(elements(member(p, "properties")))
        .extracting(e -> {
          List<String> targets = new ArrayList<>();
          elements(member(e, "targetTypes")).forEach(t -> targets.add(qname(t)));
          return qname(member(e, "property")) + " -> " + targets;
        })
        .containsExactly(
            "{" + NET + "}startNode -> [{" + RO + "}RoadNode]",
            "{" + NET + "}endNode -> [{" + RO + "}RoadNode]",
            "{" + NET + "}element -> [{" + RO + "}RoadLink, {" + RO + "}RoadNode]");
    assertThat(text(member(p, "fragmentScope"))).isEqualTo("snapshot");
    assertPassed(r);
  }

  @Test
  void linkNodeGeometryHasAOneCentimetreTolerance() {
    Requirement r = requirement("link-node-geometry");
    assertThat(r.statement().definition())
        .isEqualTo(definition("inspire-tn/link-node-geometry/1.0"));
    JsonObject p = r.statement().parameters();
    assertThat(elements(member(p, "linkTypes")))
        .extracting(ExampleProfileTest::qname)
        .containsExactly("{" + RO + "}RoadLink");
    assertThat(elements(member(p, "nodeTypes")))
        .extracting(ExampleProfileTest::qname)
        .containsExactly("{" + RO + "}RoadNode");
    assertThat(text(member(member(p, "tolerance"), "value"))).isEqualTo("0.01");
    assertThat(text(member(member(p, "tolerance"), "unit")))
        .isEqualTo("http://qudt.org/vocab/unit/M");
    assertThat(text(member(p, "fragmentScope"))).isEqualTo("snapshot");
    assertPassed(r);
  }

  @Test
  void everyDefinitionIsPinnedAndEveryArtifactAndTheProfileAreInTheIndex() {
    Map<ArtifactRef, String> index = index();
    List<ArtifactRef> refs = new ArrayList<>();
    for (Requirement r : profile().requirements()) {
      assertThat(PinnedDefinitions.MAIN).as(r.id()).contains(r.statement().definition());
      artifactRefs(r.statement().parameters(), refs);
    }
    // The schema bundle and the five codelist snapshots
    assertThat(refs).hasSize(6).doesNotHaveDuplicates();
    assertThat(index.keySet()).containsAll(refs);
    assertThat(index).containsEntry(E2e.profileRef(), "profiles/inspire-tn-road-routing-1.json");
  }

  @Test
  void theEvidenceConstraintsAreOnlyGeneric() {
    for (Requirement r : profile().requirements()) {
      EvidenceConstraints e = Objects.requireNonNull(r.evidence(), r.id());
      assertThat(e.allowedIssuers()).as(r.id()).isNull();
      assertThat(e.allowedMethods()).as(r.id()).isNull();
      assertThat(e.evidenceAccess()).as(r.id()).isNull();
      assertThat(e.allowedCoverage()).as(r.id()).containsExactly(CoverageKind.COMPLETE);
      assertThat(e.maxAssessmentAgeSeconds()).as(r.id()).isEqualTo(365L * 24 * 60 * 60);
    }
  }

  @Test
  void everyDescriptionNamesItsInspireTestsOrSaysThereIsNone() {
    Map<String, List<String>> citations =
        Map.of(
            "schema-valid",
            List.of(
                "http://inspire.ec.europa.eu/id/ats/data-tn/3.2/tn-gml",
                "Annex A.1.1",
                "Validation against INSPIRE official schema",
                "gmlas.b.2"),
            "routing-codes",
            List.of(
                "http://inspire.ec.europa.eu/id/ats/data-tn/3.2/tn-as/code-list-values",
                "Annex A.1.3",
                "tn-as.a.1",
                "neither has a test for LinkDirectionValue"),
            "descriptive-codes",
            List.of(
                "http://inspire.ec.europa.eu/id/ats/data-tn/3.2/tn-ro-as/code-list-values",
                "Annex A.1.3",
                "tn-ro-as.a.2",
                "tn-ro-as.a.3",
                "tn-ro-as.a.6"),
            "references",
            List.of(
                "There is no corresponding test",
                "http://inspire.ec.europa.eu/id/ats/data-tn/3.2/tn-ia",
                "tn-ia.b.1",
                "tn-ia.b.2"),
            "link-node-geometry",
            List.of(
                "http://inspire.ec.europa.eu/id/ats/data-tn/3.2/tn-as/network-connectivity",
                "Annex A.1.10",
                "tn-as.d.1"));
    for (Requirement r : profile().requirements()) {
      assertThat(r.description()).as(r.id()).contains(citations.get(r.id()));
      assertThat(r.description().split("\\. ")).as(r.id()).hasSizeBetween(2, 3);
    }
  }

  @Test
  void theProfileFileIsItsOwnPinnedBytes() {
    // The profile is pinned by the digest of its file bytes, not of a re-serialisation
    assertThat(Jcs.write(profile()).isValid()).isTrue();
    assertThat(E2e.profileRef().digest()).isEqualTo(Digests.sha256(E2e.profileBytes()));
  }

  private static void assertPassed(Requirement r) {
    assertThat(r.condition().operator()).isEqualTo(ComparisonOperator.EQ);
    assertThat(r.condition().expected().type()).isEqualTo(ValueType.BOOLEAN);
    assertThat(r.condition().expected().value()).isEqualTo("true");
  }

  private static String codelist(JsonValue binding) {
    String id = text(member(member(binding, "codelist"), "id"));
    assertThat(id).startsWith(CODELISTS).endsWith("/2026-12-08");
    return id.substring(CODELISTS.length(), id.length() - "/2026-12-08".length());
  }

  private static ArtifactRef definition(String path) {
    String id = "https://open-fitness-framework.org/defs/" + path;
    return PinnedDefinitions.MAIN.stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
  }
}
