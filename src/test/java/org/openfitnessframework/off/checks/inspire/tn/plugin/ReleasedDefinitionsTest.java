package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.plugin.ReleasedDefinitions.Definition;

/** PROJ-12 AC-13, AC-14, EC-6, EC-11: the rule of the released-definitions test. */
class ReleasedDefinitionsTest {

  private static final String A = "https://example.org/defs/a/1.0";
  private static final String HASH_A = "a".repeat(64);
  private static final String HASH_B = "b".repeat(64);

  private static byte[] record(String id, String version, String sha256, String by) {
    return ("{\"definitions\": [{\"id\": \""
            + id
            + "\", \"version\": \""
            + version
            + "\", \"digest\": {\"algorithm\": \"sha-256\", \"value\": \""
            + sha256
            + "\"}, \"recordedBy\": \""
            + by
            + "\"}]}")
        .getBytes(UTF_8);
  }

  private static Map<String, Definition> jar(Definition... definitions) {
    Map<String, Definition> map = new LinkedHashMap<>();
    for (Definition d : definitions) {
      map.put(d.key(), d);
    }
    return map;
  }

  private static final byte[] CHANGELOG = "# Changelog\n\n## [Unreleased]\n".getBytes(UTF_8);

  @Test
  void theRepositoryRecordIsReadableAndHasNoDuplicates() throws IOException {
    Map<Definition, String> recorded =
        ReleasedDefinitions.recorded(Files.readAllBytes(Path.of(ReleasedDefinitions.RECORD)));
    assertThat(recorded.keySet().stream().map(Definition::key).distinct().count())
        .isEqualTo(recorded.size());
  }

  @Test
  void anEmptyRecordAcceptsAnyJar() {
    assertThat(
            ReleasedDefinitions.check(
                "p.jar",
                jar(new Definition(A, "1.0", HASH_A)),
                "{\"definitions\": []}".getBytes(UTF_8),
                CHANGELOG))
        .isEmpty();
  }

  @Test
  void theSameBytesPass() {
    assertThat(
            ReleasedDefinitions.check(
                "p.jar",
                jar(new Definition(A, "1.0", HASH_A)),
                record(A, "1.0", HASH_A, "0.1.0"),
                CHANGELOG))
        .isEmpty();
  }

  @Test
  void otherBytesUnderTheSameIdAndVersionFailNamingTheDefinition() {
    assertThat(
            ReleasedDefinitions.check(
                "p.jar",
                jar(new Definition(A, "1.0", HASH_B)),
                record(A, "1.0", HASH_A, "0.1.0"),
                CHANGELOG))
        .singleElement()
        .asString()
        .contains("p.jar", A + " version 1.0", "0.1.0", HASH_A, HASH_B)
        .contains("a change needs a new definition version");
  }

  @Test
  void aNewVersionBesideTheRecordedOneIsNotAChange() {
    assertThat(
            ReleasedDefinitions.check(
                "p.jar",
                jar(new Definition(A, "1.0", HASH_A), new Definition(A, "1.1", HASH_B)),
                record(A, "1.0", HASH_A, "0.1.0"),
                CHANGELOG))
        .isEmpty();
  }

  @Test
  void aRecordedDefinitionThatIsMissingFailsUnlessTheChangelogNotesItsRemoval() {
    byte[] rec = record(A, "1.0", HASH_A, "0.1.0");
    assertThat(ReleasedDefinitions.check("p.jar", jar(), rec, CHANGELOG))
        .singleElement()
        .asString()
        .contains("is missing", "### Removed");
    byte[] noted =
        ("## [Unreleased]\n\n### Removed\n- Definition `"
                + A
                + "` (replaced by 2.0).\n\n## [0.1.0]")
            .getBytes(UTF_8);
    assertThat(ReleasedDefinitions.check("p.jar", jar(), rec, noted)).isEmpty();
    byte[] elsewhere = ("## [Unreleased]\n\n### Changed\n- `" + A + "` is gone.\n").getBytes(UTF_8);
    assertThat(ReleasedDefinitions.check("p.jar", jar(), rec, elsewhere)).hasSize(1);
  }

  @Test
  void aRecordWithAnotherDigestAlgorithmIsRefused() {
    byte[] rec =
        ("{\"definitions\": [{\"id\": \"x\", \"version\": \"1\", \"digest\": {\"algorithm\":"
                + " \"md5\", \"value\": \"0\"}, \"recordedBy\": \"0.1.0\"}]}")
            .getBytes(UTF_8);
    assertThatThrownBy(() -> ReleasedDefinitions.recorded(rec))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("sha-256");
    assertThatThrownBy(() -> ReleasedDefinitions.recorded("{}".getBytes(UTF_8)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("definitions");
  }

  @Test
  void removedNotesStopAtTheNextHeading() {
    String text = "### Removed\n- one\n\n### Added\n- two\n## [0.1.0]\n### Removed\n- three\n";
    assertThat(ReleasedDefinitions.removedNotes(text))
        .contains("one", "three")
        .doesNotContain("two");
  }
}
