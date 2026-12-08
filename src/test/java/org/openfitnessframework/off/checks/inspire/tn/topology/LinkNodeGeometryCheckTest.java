package org.openfitnessframework.off.checks.inspire.tn.topology;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.InspireTnChecksInfo;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionDefinition;
import org.openfitnessframework.off.core.model.RecordKind;
import org.openfitnessframework.off.engine.spi.CheckContext;

/** AC-1 to AC-4: the check's metadata and its definition document. */
class LinkNodeGeometryCheckTest {

  @TempDir Path tmp;

  private final LinkNodeGeometryCheck check = new LinkNodeGeometryCheck();

  private static byte[] definitionBytes() throws Exception {
    try (InputStream in =
        Objects.requireNonNull(
            new LinkNodeGeometryCheck().openDefinition(LinkNodeGeometryCheck.DEFINITION))) {
      return in.readAllBytes();
    }
  }

  private static AssertionDefinition definition() throws Exception {
    Validation<AssertionDefinition> read = AssertionDefinition.read(definitionBytes());
    assertThat(read.isValid()).as("%s", read.violations()).isTrue();
    return read.value();
  }

  private static JsonObject object(JsonObject o, String... names) {
    JsonValue v = o;
    for (String n : names) {
      v = Objects.requireNonNull(((JsonObject) v).members().get(n), n);
    }
    return (JsonObject) v;
  }

  private static List<String> strings(JsonValue array) {
    return ((JsonArray) array).elements().stream().map(v -> ((JsonString) v).value()).toList();
  }

  private static String text(JsonObject o, String name) {
    return String.valueOf(o.members().get(name));
  }

  private static void assertElementNames(JsonObject names) {
    assertThat(text(names, "minItems")).contains("1");
    JsonObject name = object(names, "items");
    assertThat(text(name, "additionalProperties")).contains("false");
    assertThat(object(name, "properties").members().keySet())
        .containsExactly("namespace", "localName");
  }

  @Test
  void hasItsIdVersionAndOneDefinition() {
    assertThat(check.id())
        .isEqualTo("https://open-fitness-framework.org/ofe/checks/inspire-tn/link-node-geometry");
    assertThat(check.version()).isEqualTo(InspireTnChecksInfo.VERSION);
    assertThat(check.definitions()).containsExactly(LinkNodeGeometryCheck.DEFINITION);
    assertThat(LinkNodeGeometryCheck.DEFINITION.id())
        .isEqualTo("https://open-fitness-framework.org/defs/inspire-tn/link-node-geometry/1.0");
    assertThat(LinkNodeGeometryCheck.DEFINITION_PATH)
        .isEqualTo("definitions/inspire-tn-link-node-geometry-1.0.json");
  }

  @Test
  void theDefinitionDocumentMatchesItsPin() throws Exception {
    assertThat(Digests.sha256(definitionBytes()))
        .isEqualTo(LinkNodeGeometryCheck.DEFINITION.digest());
  }

  @Test
  void anUnknownDefinitionCannotBeOpenedOrExecuted() throws Exception {
    ArtifactRef other =
        new ArtifactRef(LinkNodeGeometryCheck.DEFINITION_ID, Digests.sha256(new byte[] {1}));
    assertThat(check.openDefinition(other)).isNull();
    CheckContext context =
        new CheckContext(
            tmp,
            List.of(),
            new JsonObject(Map.of()),
            other,
            definition(),
            null,
            tmp.resolve("out"),
            Instant.parse("2026-01-01T00:00:00Z"),
            r -> Optional.empty());
    assertThatThrownBy(() -> check.execute(context)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theDefinitionIsAValidTestDefinitionNamingTheNetProperties() throws Exception {
    AssertionDefinition d = definition();
    assertThat(d.id()).isEqualTo(LinkNodeGeometryCheck.DEFINITION_ID);
    assertThat(d.kind()).isEqualTo(RecordKind.TEST);
    assertThat(d.interpretation())
        .contains("net:centrelineGeometry, net:startNode and net:endNode on links")
        .contains("net:geometry on nodes")
        .contains("http://inspire.ec.europa.eu/schemas/net/4.0");
    assertThat(d.indeterminateCases())
        .extracting(c -> c.substring(0, c.indexOf(':')))
        .containsExactly(
            "inapplicable",
            "FILE_NOT_ASSESSABLE",
            "NO_ASSESSABLE_LINK",
            "CHECK_PARAMETERS_INVALID",
            "CHECK_CONFIGURATION_INVALID");
  }

  @Test
  void theParameterSchemaAllowsExactlyItsMembers() throws Exception {
    JsonObject schema = definition().parameterSchema();
    assertThat(strings(Objects.requireNonNull(schema.members().get("required"))))
        .containsExactly("linkTypes", "nodeTypes", "tolerance");
    assertThat(object(schema, "properties").members().keySet())
        .containsExactly(
            "linkTypes",
            "nodeTypes",
            "tolerance",
            "projectedCrs",
            "fragmentScope",
            "internalUriPrefixes",
            "identifierRules");
    assertThat(text(schema, "additionalProperties")).contains("false");
    assertElementNames(object(schema, "properties", "linkTypes"));
    assertElementNames(object(schema, "properties", "nodeTypes"));

    JsonObject tolerance = object(schema, "properties", "tolerance");
    assertThat(text(tolerance, "additionalProperties")).contains("false");
    assertThat(strings(Objects.requireNonNull(tolerance.members().get("required"))))
        .containsExactly("value", "unit");
    JsonObject value = object(tolerance, "properties", "value");
    assertThat(text(value, "type")).contains("string");
    // OFF 0.3 section 4.1: parameters carry integers only, so a fractional tolerance is a
    // decimal string greater than 0.
    java.util.regex.Pattern decimal =
        java.util.regex.Pattern.compile(
            ((JsonString) Objects.requireNonNull(value.members().get("pattern"))).value());
    assertThat(java.util.List.of("0.5", "2", "10.25", "0.0001"))
        .allMatch(t -> decimal.matcher(t).find());
    assertThat(java.util.List.of("0", "0.0", "00.5", "01", ".5", "1.", "-1", "1e3", " 1"))
        .noneMatch(t -> decimal.matcher(t).find());
    assertThat(text(object(tolerance, "properties", "unit"), "const"))
        .contains("http://qudt.org/vocab/unit/M");

    JsonObject projected = object(schema, "properties", "projectedCrs");
    assertThat(text(projected, "minItems")).contains("1");
    assertThat(text(projected, "uniqueItems")).contains("true");
  }

  @Test
  void theResolutionMembersAreExactlyThoseOfTheReferenceDefinition() throws Exception {
    JsonObject mine = object(definition().parameterSchema(), "properties");
    JsonObject theirs;
    try (InputStream in =
        Objects.requireNonNull(
            new org.openfitnessframework.off.checks.inspire.tn.reference
                    .XmlReferenceResolutionCheck()
                .openDefinition(
                    org.openfitnessframework.off.checks.inspire.tn.reference
                        .XmlReferenceResolutionCheck.DEFINITION))) {
      theirs =
          object(
              AssertionDefinition.read(in.readAllBytes()).value().parameterSchema(), "properties");
    }
    for (String member : List.of("fragmentScope", "internalUriPrefixes", "identifierRules")) {
      assertThat(mine.members().get(member)).as(member).isEqualTo(theirs.members().get(member));
    }
  }

  @Test
  void theInterpretationStatesItsPartsInOrder() throws Exception {
    String i = definition().interpretation();
    List<Integer> parts =
        List.of(
            i.indexOf("INPUT:"),
            i.indexOf("LINKS AND ENDS:"),
            i.indexOf("NODE REFERENCES:"),
            i.indexOf("GEOMETRIES:"),
            i.indexOf("CRS AND DISTANCE:"),
            i.indexOf("JUDGEMENT:"),
            i.indexOf("OUTCOME"),
            i.indexOf("EVIDENCE:"),
            i.indexOf("NOT SAID:"));
    assertThat(parts).isSorted().doesNotContain(-1);
    assertThat(i)
        .contains("element nesting depth 100")
        .contains("EPSG 3034, 3035, 3038 to 3051 and 25828 to 25838")
        .contains("Vincenty")
        .contains("at most 0.001 m, 0.01 m, 0.1 m, 1 m, 10 m, 100 m, and above 100 m")
        .contains("maxErrorGroups (default 100)")
        .contains("LINKS_NOT_ASSESSABLE");
  }
}
