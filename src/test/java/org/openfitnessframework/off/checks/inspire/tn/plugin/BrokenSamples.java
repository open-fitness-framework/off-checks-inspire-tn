package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.openfitnessframework.off.checks.inspire.tn.plugin.SamplePlugin.MISBEHAVING_CHECK;
import static org.openfitnessframework.off.checks.inspire.tn.plugin.SamplePlugin.MISBEHAVING_CLASS;
import static org.openfitnessframework.off.checks.inspire.tn.plugin.SamplePlugin.SAMPLE_CHECK;
import static org.openfitnessframework.off.checks.inspire.tn.plugin.SamplePlugin.SAMPLE_CLASS;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.plugin.ManifestConsistency.Rule;
import org.openfitnessframework.off.checks.inspire.tn.plugin.SamplePlugin.CheckRow;
import org.openfitnessframework.off.checks.inspire.tn.plugin.SamplePlugin.DefinitionRow;

/**
 * The broken sample plug-ins of PROJ-3 AC-14: each breaks exactly one rule of the manifest
 * consistency test, and every rule has at least one.
 *
 * <p>Positions in the manifest: check 0 is {@code …/checks/sample} with the definitions {@code
 * contains-listed-words} (0) and {@code contains-word} (1); check 1 is {@code
 * …/checks/sample-misbehaving} with {@code returns-null} (0), {@code slow} (1) and {@code throws}
 * (2).
 */
final class BrokenSamples {

  private BrokenSamples() {}

  /** The id of the first definition of check 0. */
  static final String LISTED_WORDS = "https://example.org/defs/sample/contains-listed-words/1.0";

  /** The id of the second definition of check 0. */
  static final String CONTAINS_WORD = "https://example.org/defs/sample/contains-word/1.0";

  private static final String LISTED_WORDS_PATH =
      "definitions/sample-contains-listed-words-1.0.json";

  /**
   * One broken sample.
   *
   * @param name a short name, also the JAR file name
   * @param rule the one rule it breaks
   * @param check the check id the finding must name, or {@code null}
   * @param definition the definition id the finding must name, or {@code null}
   * @param change the change to the good sample
   */
  record Variant(
      String name,
      Rule rule,
      @Nullable String check,
      @Nullable String definition,
      Consumer<SamplePlugin> change) {

    /**
     * Builds the variant's model.
     *
     * @return the model
     */
    SamplePlugin model() {
      return SamplePlugin.standard().fileName(name + ".jar").with(change);
    }

    @Override
    public String toString() {
      return name + " → " + rule;
    }
  }

  /**
   * All broken samples.
   *
   * @return the variants
   */
  @SuppressWarnings("unchecked")
  static List<Variant> all() {
    List<Variant> v = new ArrayList<>();
    // AC-8 and EC-1: service file and manifest belong together
    v.add(
        new Variant(
            "no-service-file",
            Rule.MANIFEST_AND_SERVICE_FILE,
            null,
            null,
            s -> s.serviceFile(null)));
    v.add(
        new Variant(
            "no-manifest",
            Rule.MANIFEST_AND_SERVICE_FILE,
            null,
            null,
            SamplePlugin::withoutManifest));
    // AC-8: shape of the manifest
    v.add(
        new Variant(
            "manifest-too-large",
            Rule.MANIFEST_SIZE,
            null,
            null,
            s -> s.manifestText(t -> t + " ".repeat(ManifestConsistency.MAX_MANIFEST_BYTES))));
    v.add(
        new Variant(
            "manifest-truncated",
            Rule.MANIFEST_JSON,
            null,
            null,
            s -> s.manifestText(t -> t.substring(0, t.length() / 2))));
    v.add(
        new Variant(
            "manifest-array",
            Rule.MANIFEST_JSON,
            null,
            null,
            s -> s.manifestText(t -> "[" + t + "]")));
    v.add(
        new Variant(
            "manifest-extra-member",
            Rule.MANIFEST_MEMBERS,
            null,
            null,
            s -> s.manifest().put("generator", "hand")));
    v.add(
        new Variant(
            "manifest-format-v2",
            Rule.MANIFEST_FORMAT,
            null,
            null,
            s ->
                s.manifest()
                    .put("format", "https://open-fitness-framework.org/ofe/plugin-manifest/v2")));
    v.add(
        new Variant(
            "manifest-no-checks",
            Rule.MANIFEST_CHECKS,
            null,
            null,
            s -> s.manifest().put("checks", new ArrayList<>())));
    v.add(
        new Variant(
            "check-extra-member",
            Rule.CHECK_MEMBERS,
            SAMPLE_CHECK,
            null,
            s -> s.manifestCheck(0).put("name", "Sample")));
    v.add(
        new Variant(
            "check-id-relative",
            Rule.CHECK_ID,
            "checks/sample",
            null,
            s -> s.manifestCheck(0).put("id", "checks/sample")));
    v.add(
        new Variant(
            "check-version-blank",
            Rule.CHECK_VERSION,
            SAMPLE_CHECK,
            null,
            s -> s.manifestCheck(0).put("version", " ")));
    v.add(
        new Variant(
            "check-no-definitions",
            Rule.CHECK_DEFINITIONS,
            SAMPLE_CHECK,
            null,
            s -> s.manifestCheck(0).put("definitions", new ArrayList<>())));
    v.add(
        new Variant(
            "definition-extra-member",
            Rule.DEFINITION_MEMBERS,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> s.manifestDefinition(0, 0).put("mediaType", "application/json")));
    v.add(
        new Variant(
            "definition-missing-member",
            Rule.DEFINITION_MEMBERS,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> s.manifestDefinition(0, 0).remove("definitionPlugin")));
    v.add(
        new Variant(
            "definition-ref-sha1",
            Rule.DEFINITION_REF,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> {
              Map<String, Object> ref =
                  (Map<String, Object>)
                      Objects.requireNonNull(s.manifestDefinition(0, 0).get("definition"));
              ((Map<String, Object>) Objects.requireNonNull(ref.get("digest")))
                  .put("algorithm", "sha-1");
            }));
    v.add(
        new Variant(
            "definition-plugin-flag-string",
            Rule.DEFINITION_PLUGIN_FLAG,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> s.manifestDefinition(0, 0).put("definitionPlugin", "false")));
    // AC-9 and EC-3: paths
    for (String[] path :
        new String[][] {
          {"path-absolute", "/" + LISTED_WORDS_PATH},
          {"path-backslash", LISTED_WORDS_PATH.replace('/', '\\')},
          {"path-dot", "definitions/./sample-contains-listed-words-1.0.json"},
          {"path-dot-dot", "definitions/../definitions/sample-contains-listed-words-1.0.json"},
        }) {
      v.add(
          new Variant(
              path[0],
              Rule.PATH_FORM,
              SAMPLE_CHECK,
              LISTED_WORDS,
              s -> s.manifestDefinition(0, 0).put("path", path[1])));
    }
    v.add(
        new Variant(
            "path-outside-definitions",
            Rule.PATH_LOCATION,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> {
              s.resource(
                  "sample-defs/sample-contains-listed-words-1.0.json",
                  SamplePlugin.definitionBytes("contains-listed-words"));
              s.manifestDefinition(0, 0)
                  .put("path", "sample-defs/sample-contains-listed-words-1.0.json");
            }));
    v.add(
        new Variant(
            "path-missing",
            Rule.PATH_ENTRY,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> s.manifestDefinition(0, 0).put("path", "definitions/missing.json")));
    v.add(
        new Variant(
            "path-directory",
            Rule.PATH_ENTRY,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> {
              s.directory("definitions/listed/");
              s.manifestDefinition(0, 0).put("path", "definitions/listed");
            }));
    // AC-9: the document at the path
    v.add(
        new Variant(
            "definition-bytes-changed",
            Rule.DEFINITION_DIGEST,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s ->
                s.resource(
                    LISTED_WORDS_PATH,
                    (new String(
                                SamplePlugin.definitionBytes("contains-listed-words"),
                                StandardCharsets.UTF_8)
                            + "\n")
                        .getBytes(StandardCharsets.UTF_8))));
    v.add(
        new Variant(
            "definition-invalid",
            Rule.DEFINITION_VALID,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s ->
                s.replaceDocument(
                    "contains-listed-words",
                    text("contains-listed-words")
                        .replace("\"kind\": \"test\"", "\"kind\": \"verdict\"")
                        .getBytes(StandardCharsets.UTF_8))));
    v.add(
        new Variant(
            "definition-other-id",
            Rule.DEFINITION_ID,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s ->
                s.replaceDocument(
                    "contains-listed-words",
                    text("contains-listed-words")
                        .replace(LISTED_WORDS, "https://example.org/defs/sample/other/1.0")
                        .getBytes(StandardCharsets.UTF_8))));
    // AC-10: classes
    v.add(
        new Variant(
            "service-class-missing",
            Rule.CHECK_CLASS,
            null,
            null,
            s ->
                s.serviceFile(
                    MISBEHAVING_CLASS
                        + "\n"
                        + SamplePlugin.BASE_PACKAGE
                        + ".NoSuchCheck\n"
                        + SAMPLE_CLASS
                        + "\n")));
    v.add(
        new Variant(
            "service-class-not-a-check",
            Rule.CHECK_CLASS,
            null,
            null,
            s ->
                s.serviceFile(
                    SamplePlugin.BASE_PACKAGE
                        + ".Catalog\n"
                        + MISBEHAVING_CLASS
                        + "\n"
                        + SAMPLE_CLASS
                        + "\n")));
    v.add(
        new Variant(
            "service-file-without-check",
            Rule.CHECKS_ONE_TO_ONE,
            MISBEHAVING_CHECK,
            null,
            s -> s.serviceFile(SAMPLE_CLASS + "\n")));
    v.add(
        new Variant(
            "manifest-without-check",
            Rule.CHECKS_ONE_TO_ONE,
            MISBEHAVING_CHECK,
            null,
            s -> ((List<Object>) Objects.requireNonNull(s.manifest().get("checks"))).remove(1)));
    v.add(
        new Variant(
            "duplicate-check-id",
            Rule.DUPLICATE_CHECK_ID,
            SAMPLE_CHECK,
            null,
            s -> {
              s.checkRow(
                  MISBEHAVING_CLASS, c -> new CheckRow(c.className(), SAMPLE_CHECK, c.version()));
              s.manifestCheck(1).put("id", SAMPLE_CHECK);
            }));
    v.add(
        new Variant(
            "duplicate-definition",
            Rule.DUPLICATE_DEFINITION,
            MISBEHAVING_CHECK,
            CONTAINS_WORD,
            s -> {
              DefinitionRow word =
                  s.definitions().stream()
                      .filter(d -> d.id().equals(CONTAINS_WORD))
                      .findFirst()
                      .orElseThrow();
              s.definitions()
                  .add(
                      new DefinitionRow(
                          MISBEHAVING_CLASS,
                          word.id(),
                          word.digest(),
                          word.openPath(),
                          word.plugin()));
              ((List<Object>) Objects.requireNonNull(s.manifestCheck(1).get("definitions")))
                  .add(0, new LinkedHashMap<>(s.manifestDefinition(0, 1)));
            }));
    v.add(
        new Variant(
            "version-mismatch",
            Rule.VERSION_MATCH,
            SAMPLE_CHECK,
            null,
            s -> s.checkRow(SAMPLE_CLASS, c -> new CheckRow(c.className(), c.id(), "0.0.1"))));
    v.add(
        new Variant(
            "definitions-missing-in-class",
            Rule.DEFINITIONS_MATCH,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> s.definitions().removeIf(d -> d.id().equals(LISTED_WORDS))));
    v.add(
        new Variant(
            "definitions-missing-in-manifest",
            Rule.DEFINITIONS_MATCH,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s ->
                ((List<Object>) Objects.requireNonNull(s.manifestCheck(0).get("definitions")))
                    .remove(0)));
    v.add(
        new Variant(
            "plugin-flag-true-without-plugin",
            Rule.DEFINITION_PLUGIN_MATCH,
            SAMPLE_CHECK,
            LISTED_WORDS,
            s -> s.manifestDefinition(0, 0).put("definitionPlugin", true)));
    v.add(
        new Variant(
            "plugin-flag-false-with-plugin",
            Rule.DEFINITION_PLUGIN_MATCH,
            SAMPLE_CHECK,
            CONTAINS_WORD,
            s -> s.manifestDefinition(0, 1).put("definitionPlugin", false)));
    // AC-11
    v.add(
        new Variant(
            "open-definition-other-bytes",
            Rule.OPEN_DEFINITION_BYTES,
            SAMPLE_CHECK,
            CONTAINS_WORD,
            s -> {
              String copy = "definitions/copy/sample-contains-word-1.0.json";
              s.resource(copy, SamplePlugin.definitionBytes("contains-listed-words"));
              s.definitions()
                  .replaceAll(d ->
                      d.id().equals(CONTAINS_WORD)
                          ? new DefinitionRow(d.className(), d.id(), d.digest(), copy, d.plugin())
                          : d);
            }));
    // AC-12
    v.add(
        new Variant(
            "plugin-version",
            Rule.PLUGIN_VERSION,
            SAMPLE_CHECK,
            null,
            s -> {
              s.checkRow(SAMPLE_CLASS, c -> new CheckRow(c.className(), c.id(), "0.0.1"));
              s.manifestCheck(0).put("version", "0.0.1");
            }));
    // AC-13
    v.add(
        new Variant(
            "manifest-unsorted",
            Rule.MANIFEST_SORTED,
            SAMPLE_CHECK,
            null,
            s ->
                Collections.reverse(
                    (List<Object>) Objects.requireNonNull(s.manifest().get("checks")))));
    v.add(
        new Variant(
            "service-file-unsorted",
            Rule.SERVICE_FILE_SORTED,
            null,
            null,
            s -> s.serviceFile(SAMPLE_CLASS + "\n" + MISBEHAVING_CLASS + "\n")));
    v.add(
        new Variant(
            "service-file-comment",
            Rule.SERVICE_FILE_SORTED,
            null,
            null,
            s -> s.serviceFile("# checks\n" + MISBEHAVING_CLASS + "\n" + SAMPLE_CLASS + "\n")));
    return v;
  }

  private static String text(String name) {
    return new String(SamplePlugin.definitionBytes(name), StandardCharsets.UTF_8);
  }
}
