package org.openfitnessframework.off.checks.inspire.tn.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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

/** AC-1 to AC-4: the check's metadata and its definition document. */
class XmlReferenceResolutionCheckTest {

  @TempDir Path tmp;

  private final XmlReferenceResolutionCheck check = new XmlReferenceResolutionCheck();

  private static byte[] definitionBytes() throws Exception {
    try (InputStream in =
        Objects.requireNonNull(
            new XmlReferenceResolutionCheck()
                .openDefinition(XmlReferenceResolutionCheck.DEFINITION))) {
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

  private static void assertElementName(JsonObject name) {
    assertThat(text(name, "additionalProperties")).contains("false");
    assertThat(object(name, "properties").members().keySet())
        .containsExactly("namespace", "localName");
    assertThat(strings(Objects.requireNonNull(name.members().get("required"))))
        .containsExactly("namespace", "localName");
  }

  private static void assertElementNames(JsonObject names) {
    assertThat(text(names, "minItems")).contains("1");
    assertElementName(object(names, "items"));
  }

  @Test
  void hasItsIdVersionAndOneDefinition() {
    assertThat(check.id())
        .isEqualTo("https://open-fitness-framework.org/ofe/checks/xml-reference-resolution");
    assertThat(check.version()).isEqualTo(InspireTnChecksInfo.VERSION);
    assertThat(check.version()).isEqualTo(System.getProperty("plugin.version"));
    assertThat(check.definitions()).containsExactly(XmlReferenceResolutionCheck.DEFINITION);
    assertThat(XmlReferenceResolutionCheck.DEFINITION.id())
        .isEqualTo("https://open-fitness-framework.org/defs/xml-reference-resolution/1.0");
  }

  @Test
  void theDefinitionDocumentMatchesItsPin() throws Exception {
    assertThat(Digests.sha256(definitionBytes()))
        .isEqualTo(XmlReferenceResolutionCheck.DEFINITION.digest());
  }

  @Test
  void anUnknownDefinitionCannotBeOpenedOrExecuted() throws Exception {
    ArtifactRef other =
        new ArtifactRef(XmlReferenceResolutionCheck.DEFINITION_ID, Digests.sha256(new byte[] {1}));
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
  void theDefinitionIsAValidTestDefinition() throws Exception {
    AssertionDefinition d = definition();
    assertThat(d.id()).isEqualTo(XmlReferenceResolutionCheck.DEFINITION_ID);
    assertThat(d.kind()).isEqualTo(RecordKind.TEST);
    assertThat(d.indeterminateCases())
        .extracting(c -> c.substring(0, c.indexOf(':')))
        .containsExactly(
            "inapplicable",
            "FILE_NOT_ASSESSABLE",
            "CHECK_PARAMETERS_INVALID",
            "CHECK_CONFIGURATION_INVALID");
  }

  @Test
  void theParameterSchemaAllowsExactlyItsMembers() throws Exception {
    JsonObject schema = definition().parameterSchema();
    assertThat(strings(Objects.requireNonNull(schema.members().get("required"))))
        .containsExactly("properties");
    assertThat(object(schema, "properties").members().keySet())
        .containsExactly("properties", "fragmentScope", "internalUriPrefixes", "identifierRules");
    assertThat(text(schema, "additionalProperties")).contains("false");

    JsonObject properties = object(schema, "properties", "properties");
    assertThat(text(properties, "minItems")).contains("1");
    JsonObject entry = object(properties, "items");
    assertThat(text(entry, "additionalProperties")).contains("false");
    assertThat(strings(Objects.requireNonNull(entry.members().get("required"))))
        .containsExactly("property");
    assertThat(object(entry, "properties").members().keySet())
        .containsExactly("property", "featureTypes", "targetTypes");
    assertElementName(object(entry, "properties", "property"));
    assertElementNames(object(entry, "properties", "featureTypes"));
    assertElementNames(object(entry, "properties", "targetTypes"));

    JsonObject scope = object(schema, "properties", "fragmentScope");
    assertThat(strings(Objects.requireNonNull(scope.members().get("enum"))))
        .containsExactly("file", "snapshot");

    JsonObject prefixes = object(schema, "properties", "internalUriPrefixes");
    assertThat(text(prefixes, "minItems")).contains("1");
    assertThat(text(prefixes, "uniqueItems")).contains("true");
    assertThat(text(object(prefixes, "items"), "pattern")).contains("[uU][rR][nN]:");

    JsonObject rules = object(schema, "properties", "identifierRules");
    assertThat(text(rules, "minItems")).contains("1");
    JsonObject rule = object(rules, "items");
    assertThat(text(rule, "additionalProperties")).contains("false");
    assertThat(strings(Objects.requireNonNull(rule.members().get("required"))))
        .containsExactly("property", "parts", "template");
    assertElementName(object(rule, "properties", "property"));
    assertElementNames(object(rule, "properties", "parts"));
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
            i.indexOf("CHECKED REFERENCES:"),
            i.indexOf("CLASSES:"),
            i.indexOf("RESOLUTION:"),
            i.indexOf("IDENTIFIERS:"),
            i.indexOf("NOT ASSESSABLE:"),
            i.indexOf("OUTCOME"),
            i.indexOf("EVIDENCE:"),
            i.indexOf("NOT SAID:"));
    assertThat(parts).isSorted().doesNotContain(-1);
    assertThat(i)
        .contains("element nesting depth 100")
        .contains("with fragmentScope file (the default)")
        .contains("without internalUriPrefixes every absolute reference is external")
        .contains("TARGET_NOT_ASSESSABLE")
        .contains("maxErrorGroups (default 100)")
        .contains("at most 256 characters");
  }
}
