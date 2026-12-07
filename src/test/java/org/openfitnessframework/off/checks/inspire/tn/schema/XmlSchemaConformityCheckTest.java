package org.openfitnessframework.off.checks.inspire.tn.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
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

/** AC-1, AC-2: the check's metadata and its definition document. */
class XmlSchemaConformityCheckTest {

  @TempDir Path tmp;

  private final XmlSchemaConformityCheck check = new XmlSchemaConformityCheck();

  private static byte[] definitionBytes() throws Exception {
    try (InputStream in =
        Objects.requireNonNull(
            new XmlSchemaConformityCheck().openDefinition(XmlSchemaConformityCheck.DEFINITION))) {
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

  @Test
  void hasItsIdVersionAndOneDefinition() {
    assertThat(check.id())
        .isEqualTo("https://open-fitness-framework.org/ofe/checks/xml-schema-conformity");
    assertThat(check.version()).isEqualTo(InspireTnChecksInfo.VERSION);
    assertThat(check.version()).isEqualTo(System.getProperty("plugin.version"));
    assertThat(check.definitions()).containsExactly(XmlSchemaConformityCheck.DEFINITION);
    assertThat(XmlSchemaConformityCheck.DEFINITION.id())
        .isEqualTo("https://open-fitness-framework.org/defs/xml-schema-conformity/1.0");
  }

  @Test
  void theDefinitionDocumentMatchesItsPin() throws Exception {
    assertThat(Digests.sha256(definitionBytes()))
        .isEqualTo(XmlSchemaConformityCheck.DEFINITION.digest());
  }

  @Test
  void anUnknownDefinitionCannotBeOpened() throws Exception {
    ArtifactRef other =
        new ArtifactRef(XmlSchemaConformityCheck.DEFINITION_ID, Digests.sha256(new byte[] {1}));
    assertThat(check.openDefinition(other)).isNull();
  }

  @Test
  void theDefinitionIsAValidTestDefinition() throws Exception {
    AssertionDefinition d = definition();
    assertThat(d.id()).isEqualTo(XmlSchemaConformityCheck.DEFINITION_ID);
    assertThat(d.kind()).isEqualTo(RecordKind.TEST);
    assertThat(d.indeterminateCases())
        .extracting(c -> c.substring(0, c.indexOf(':')))
        .containsExactly(
            "SCHEMA_BUNDLE_UNAVAILABLE",
            "SCHEMA_BUNDLE_INVALID",
            "CHECK_CONFIGURATION_INVALID",
            "FILE_NOT_ASSESSABLE");
  }

  @Test
  void theParameterSchemaAllowsExactlyTheBundleAndTheEntrySchemas() throws Exception {
    JsonObject schema = definition().parameterSchema();
    assertThat(strings(Objects.requireNonNull(schema.members().get("required"))))
        .containsExactly("schema", "entrySchemas");
    assertThat(object(schema, "properties").members().keySet())
        .containsExactly("schema", "entrySchemas");
    assertThat(String.valueOf(schema.members().get("additionalProperties"))).contains("false");
    JsonObject ref = object(schema, "properties", "schema");
    assertThat(strings(Objects.requireNonNull(ref.members().get("required"))))
        .containsExactly("id", "digest");
    assertThat(String.valueOf(ref.members().get("additionalProperties"))).contains("false");
    JsonObject digest = object(ref, "properties", "digest");
    assertThat(String.valueOf(digest.members().get("additionalProperties"))).contains("false");
    assertThat(object(digest, "properties", "algorithm").members().get("const"))
        .isEqualTo(new JsonString("sha-256"));
    JsonObject entries = object(schema, "properties", "entrySchemas");
    assertThat(String.valueOf(entries.members().get("minItems"))).contains("1");
    assertThat(String.valueOf(entries.members().get("uniqueItems"))).contains("true");
    assertThat(
            ((JsonString) Objects.requireNonNull(object(entries, "items").members().get("pattern")))
                .value())
        .isEqualTo("^[hH][tT][tT][pP][sS]?://[^\\s]+$");
  }

  @Test
  void theDefinitionDoesNotMentionInspire() throws Exception {
    String text = new String(definitionBytes(), java.nio.charset.StandardCharsets.UTF_8);
    assertThat(text.toLowerCase(Locale.ROOT)).doesNotContain("inspire");
  }

  @Test
  void theInterpretationStatesItsPartsInOrder() throws Exception {
    String i = definition().interpretation();
    int input = i.indexOf("INPUT:");
    int schemas = i.indexOf("SCHEMAS:");
    int outcome = i.indexOf("OUTCOME:");
    int warnings = i.indexOf("WARNINGS");
    int evidence = i.indexOf("EVIDENCE:");
    int notSaid = i.indexOf("NOT SAID:");
    assertThat(List.of(input, schemas, outcome, warnings, evidence, notSaid))
        .isSorted()
        .doesNotContain(-1);
    assertThat(i.substring(input, schemas))
        .contains("element nesting depth 100")
        .contains("attributes per element 100")
        .contains("1,000 characters")
        .contains("16,777,216 characters")
        .contains("DOCTYPE");
    assertThat(i.substring(schemas, outcome)).contains("XML Schema 1.0").contains("<host>/<path>");
    assertThat(i.substring(outcome, warnings))
        .contains("earl:inapplicable")
        .contains("earl:failed")
        .contains("FILE_NOT_ASSESSABLE")
        .contains("earl:passed");
    assertThat(i.substring(evidence, notSaid))
        .contains("maxErrorGroups (default 100)")
        .contains("maxOccurrencesPerGroup (default 100)");
  }

  @Test
  void anotherDefinitionIsRefused() throws Exception {
    ArtifactRef other =
        new ArtifactRef("https://example.org/defs/other/1.0", Digests.sha256(new byte[] {2}));
    CheckContext context =
        new CheckContext(
            tmp,
            List.of(),
            new JsonObject(Map.of()),
            other,
            definition(),
            null,
            tmp,
            Instant.parse("2026-01-01T00:00:00Z"),
            r -> Optional.empty());
    assertThatThrownBy(() -> check.execute(context)).isInstanceOf(IllegalArgumentException.class);
  }
}
