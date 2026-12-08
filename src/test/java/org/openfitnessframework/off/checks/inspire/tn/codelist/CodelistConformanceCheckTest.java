package org.openfitnessframework.off.checks.inspire.tn.codelist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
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
class CodelistConformanceCheckTest {

  @TempDir Path tmp;

  private final CodelistConformanceCheck check = new CodelistConformanceCheck();

  private static byte[] definitionBytes() throws Exception {
    try (InputStream in =
        Objects.requireNonNull(
            new CodelistConformanceCheck().openDefinition(CodelistConformanceCheck.DEFINITION))) {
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

  @Test
  void hasItsIdVersionAndOneDefinition() {
    assertThat(check.id())
        .isEqualTo("https://open-fitness-framework.org/ofe/checks/codelist-conformance");
    assertThat(check.version()).isEqualTo(InspireTnChecksInfo.VERSION);
    assertThat(check.version()).isEqualTo(System.getProperty("plugin.version"));
    assertThat(check.definitions()).containsExactly(CodelistConformanceCheck.DEFINITION);
    assertThat(CodelistConformanceCheck.DEFINITION.id())
        .isEqualTo("https://open-fitness-framework.org/defs/codelist-conformance/1.0");
  }

  @Test
  void theDefinitionDocumentMatchesItsPin() throws Exception {
    assertThat(Digests.sha256(definitionBytes()))
        .isEqualTo(CodelistConformanceCheck.DEFINITION.digest());
  }

  @Test
  void anUnknownDefinitionCannotBeOpenedOrExecuted() throws Exception {
    ArtifactRef other =
        new ArtifactRef(CodelistConformanceCheck.DEFINITION_ID, Digests.sha256(new byte[] {1}));
    assertThat(check.openDefinition(other)).isNull();
    CheckContext context =
        new CheckContext(
            tmp,
            List.of(),
            new JsonObject(java.util.Map.of()),
            other,
            definition(),
            null,
            tmp.resolve("out"),
            Instant.parse("2026-01-01T00:00:00Z"),
            r -> Optional.empty());
    assertThatThrownBy(() -> check.execute(context)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theDefinitionIsAValidMeasurementDefinition() throws Exception {
    AssertionDefinition d = definition();
    assertThat(d.id()).isEqualTo(CodelistConformanceCheck.DEFINITION_ID);
    assertThat(d.kind()).isEqualTo(RecordKind.MEASUREMENT);
    JsonObject raw = d.toJson();
    assertThat(text(raw, "valueType")).contains("decimal");
    assertThat(text(raw, "unit")).contains("http://qudt.org/vocab/unit/UNITLESS");
    assertThat(text(object(raw, "range"), "minimum")).contains("0");
    assertThat(text(object(raw, "range"), "maximum")).contains("1");
    assertThat(object(raw, "requiredDetails").members().keySet())
        .containsExactly("countedValues", "validValues");
    assertThat(d.requiredDetails()).containsOnlyKeys("countedValues", "validValues");
    assertThat(d.unit()).isEqualTo("http://qudt.org/vocab/unit/UNITLESS");
    assertThat(d.indeterminateCases())
        .extracting(c -> c.substring(0, c.indexOf(':')))
        .containsExactly(
            "inapplicable",
            "FILE_NOT_ASSESSABLE",
            "CODELIST_UNAVAILABLE",
            "CODELIST_INVALID",
            "CHECK_PARAMETERS_INVALID",
            "CHECK_CONFIGURATION_INVALID");
  }

  @Test
  void theParameterSchemaAllowsExactlyTheBindings() throws Exception {
    JsonObject schema = definition().parameterSchema();
    assertThat(strings(Objects.requireNonNull(schema.members().get("required"))))
        .containsExactly("bindings");
    assertThat(object(schema, "properties").members().keySet()).containsExactly("bindings");
    assertThat(text(schema, "additionalProperties")).contains("false");
    JsonObject bindings = object(schema, "properties", "bindings");
    assertThat(text(bindings, "minItems")).contains("1");
    JsonObject binding = object(bindings, "items");
    assertThat(text(binding, "additionalProperties")).contains("false");
    assertThat(strings(Objects.requireNonNull(binding.members().get("required"))))
        .containsExactly("property", "codelist");
    assertThat(object(binding, "properties").members().keySet())
        .containsExactly("property", "featureTypes", "codelist", "extensionValues", "voidValues");
    JsonObject property = object(binding, "properties", "property");
    assertThat(text(property, "additionalProperties")).contains("false");
    assertThat(object(property, "properties").members().keySet())
        .containsExactly("namespace", "localName");
    JsonObject types = object(binding, "properties", "featureTypes");
    assertThat(text(types, "minItems")).contains("1");
    assertThat(text(object(types, "items"), "additionalProperties")).contains("false");
    JsonObject ref = object(binding, "properties", "codelist");
    assertThat(text(ref, "additionalProperties")).contains("false");
    assertThat(text(object(ref, "properties", "digest"), "additionalProperties")).contains("false");
    assertThat(
            strings(
                Objects.requireNonNull(
                    object(binding, "properties", "extensionValues").members().get("enum"))))
        .containsExactly("invalid", "valid", "excluded");
    assertThat(
            strings(
                Objects.requireNonNull(
                    object(binding, "properties", "voidValues").members().get("enum"))))
        .containsExactly("excluded", "invalid", "valid");
  }

  @Test
  void theDefinitionDoesNotMentionInspire() throws Exception {
    String text = new String(definitionBytes(), StandardCharsets.UTF_8);
    assertThat(text.toLowerCase(Locale.ROOT)).doesNotContain("inspire");
  }

  @Test
  void theInterpretationStatesItsPartsInOrder() throws Exception {
    String i = definition().interpretation();
    List<Integer> parts =
        List.of(
            i.indexOf("INPUT:"),
            i.indexOf("CODED VALUES:"),
            i.indexOf("COMPARISON:"),
            i.indexOf("SNAPSHOTS:"),
            i.indexOf("COUNTING:"),
            i.indexOf("VALUE:"),
            i.indexOf("INDETERMINATE CASES"),
            i.indexOf("EVIDENCE:"),
            i.indexOf("NOT SAID:"));
    assertThat(parts).isSorted().doesNotContain(-1);
    assertThat(i)
        .contains("element nesting depth 100")
        .contains("truncated downward to 12 decimal places")
        .contains("excluded (default)")
        .contains("invalid (default)")
        .contains("maxErrorGroups (default 100)")
        .contains("at most 256 characters");
  }
}
