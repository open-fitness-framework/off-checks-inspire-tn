package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Artifact;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessed;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessment;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Snapshot;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Statement;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.engine.registry.CheckSource;
import org.openfitnessframework.off.engine.registry.RegisteredCheck;

/**
 * The sample plug-in, packaged as a JAR, through the real engine (PROJ-3 AC-5, AC-16 to AC-23,
 * EC-5, EC-6, EC-9). Each test states only its snapshot, statements, artifacts and the records it
 * expects.
 */
class EngineHarnessIT {

  private static final ArtifactRef CONTAINS_WORD = SamplePlugin.definition("contains-word");
  private static final ArtifactRef LISTED_WORDS = SamplePlugin.definition("contains-listed-words");
  private static final Artifact ROAD_WORDS =
      Artifact.text("https://example.org/artifacts/road-words", "road link node");
  private static final Artifact RAIL_WORDS =
      Artifact.text("https://example.org/artifacts/rail-words", "rail track station");

  @TempDir static Path build;
  private static Path sampleJar = Path.of("not built");
  private static EngineHarness harness;

  @BeforeAll
  static void loadTheSample() {
    sampleJar = SamplePlugin.standard().build(build);
    harness = EngineHarness.forJar(sampleJar);
  }

  @AfterAll
  static void close() {
    harness.close();
  }

  private static Statement word(String word) {
    return Statement.of(CONTAINS_WORD, "{\"word\": \"" + word + "\"}");
  }

  private static Statement listed(Artifact list) {
    return Statement.of(LISTED_WORDS, "{\"wordList\": " + list.refJson() + "}");
  }

  @Test
  void everyCheckOfTheManifestIsRegisteredFromThePluginJar() {
    assertThat(harness.registry().checks())
        .extracting(RegisteredCheck::id)
        .containsExactly(SamplePlugin.SAMPLE_CHECK, SamplePlugin.MISBEHAVING_CHECK);
    assertThat(harness.registry().checks())
        .extracting(RegisteredCheck::source)
        .containsOnly(CheckSource.plugin(sampleJar.getFileName().toString()));
    assertThat(harness.registry().checks().get(0).source())
        .hasToString("plug-in " + sampleJar.getFileName());
  }

  @Test
  void aSnapshotThatMeetsTheDefinitionPassesAndOneThatDoesNotFails() {
    Assessed meets =
        harness.assess(Assessment.of(Snapshot.text("a.txt", "A road link."), word("road")));
    Assessed misses =
        harness.assess(Assessment.of(Snapshot.text("a.txt", "A rail track."), word("road")));

    assertThat(meets.record(0).outcome()).isEqualTo(Outcome.PASSED);
    assertThat(misses.record(0).outcome()).isEqualTo(Outcome.FAILED);
  }

  @Test
  void theRecordCarriesDetailsAndTheStoredEvidence() {
    RecordResult record =
        harness
            .assess(Assessment.of(Snapshot.text("a.txt", "A road link."), word("road")))
            .record(0);

    assertThat(record.id()).isEqualTo("s1");
    assertThat(record.definition()).isEqualTo(CONTAINS_WORD);
    assertThat(record.details()).isNotNull();
    assertThat(record.evidence())
        .singleElement()
        .satisfies(e -> {
          assertThat(e.mediaType()).isEqualTo("application/json");
          assertThat(e.role()).isEqualTo(EvidenceRole.LOG);
          assertThat(e.text()).isEqualTo("{\"files\":1,\"words\":3,\"missing\":0}");
        });
  }

  @Test
  void theCheckReadsTheArtifactNamedInItsParameters() {
    Snapshot snapshot = Snapshot.text("a.txt", "Every road link ends at a node.");
    Assessed result =
        harness.assess(
            Assessment.of(snapshot, listed(ROAD_WORDS), listed(RAIL_WORDS))
                .withArtifacts(ROAD_WORDS, RAIL_WORDS));

    assertThat(result.record(0).outcome()).isEqualTo(Outcome.PASSED);
    assertThat(result.record(1).outcome()).isEqualTo(Outcome.FAILED);
  }

  @Test
  void anExistingArtifactDirectoryIsUsedAsIs(@TempDir Path artifacts) throws Exception {
    Files.writeString(artifacts.resolve("words.txt"), "road", StandardCharsets.UTF_8);
    Artifact words = Artifact.text("https://example.org/artifacts/words", "road");
    Files.writeString(
        artifacts.resolve("artifacts.json"),
        "{\"artifacts\": [{\"id\": \""
            + words.id()
            + "\", \"digest\": {\"algorithm\": \"sha-256\", \"value\": \""
            + words.ref().digest().value()
            + "\"}, \"path\": \"words.txt\"}]}",
        StandardCharsets.UTF_8);

    Assessed result =
        harness.assess(
            Assessment.of(Snapshot.text("a.txt", "road"), listed(words))
                .withArtifactDirectory(artifacts));

    assertThat(result.record(0).outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void aDirectorySnapshotHandsOnlyTheListedFilesToTheCheck(@TempDir Path data) throws Exception {
    Files.createDirectories(data.resolve("sub"));
    Files.writeString(data.resolve("a.txt"), "rail", StandardCharsets.UTF_8);
    Files.writeString(data.resolve("sub/b.txt"), "track", StandardCharsets.UTF_8);
    Files.writeString(data.resolve("c.txt"), "road", StandardCharsets.UTF_8);

    Assessed listedOnly =
        harness.assess(Assessment.of(Snapshot.directory(data, "a.txt", "sub/b.txt"), word("road")));
    Assessed all =
        harness.assess(
            Assessment.of(Snapshot.directory(data, "a.txt", "c.txt", "sub/b.txt"), word("road")));

    assertThat(listedOnly.record(0).outcome()).isEqualTo(Outcome.FAILED);
    assertThat(all.record(0).outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void aCheckThatRunsPastItsTimeoutIsCantTellWithCheckTimeout() {
    RecordResult record =
        harness
            .assess(
                Assessment.of(
                        Snapshot.text("a.txt", "x"), Statement.of(SamplePlugin.definition("slow")))
                    .withCheckTimeout(Duration.ofMillis(500)))
            .record(0);

    assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(record.limitationCodes()).containsExactly("CHECK_TIMEOUT");
  }

  @Test
  void aStatementWithoutRegisteredCheckIsUntestedWithNoCheck() {
    ArtifactRef unknown =
        new ArtifactRef("https://example.org/defs/sample/unknown/1.0", CONTAINS_WORD.digest());
    RecordResult record =
        harness.assess(Assessment.of(Snapshot.text("a.txt", "x"), Statement.of(unknown))).record(0);

    assertThat(record.outcome()).isEqualTo(Outcome.UNTESTED);
    assertThat(record.limitationCodes()).containsExactly("NO_CHECK");
  }

  @Test
  void aDefinitionWithAnotherDigestIsUntestedWithNoCheck() {
    ArtifactRef otherDigest =
        new ArtifactRef(CONTAINS_WORD.id(), new Digest("sha-256", "0".repeat(64)));
    RecordResult record =
        harness
            .assess(
                Assessment.of(
                    Snapshot.text("a.txt", "road"),
                    Statement.of(otherDigest, "{\"word\": \"road\"}")))
            .record(0);

    assertThat(record.outcome()).isEqualTo(Outcome.UNTESTED);
    assertThat(record.limitationCodes()).containsExactly("NO_CHECK");
  }

  @Test
  void aCheckThatThrowsOrReturnsNullIsCantTellWithCheckFailed() {
    Assessed result =
        harness.assess(
            Assessment.of(
                Snapshot.text("a.txt", "x"),
                Statement.of(SamplePlugin.definition("throws")),
                Statement.of(SamplePlugin.definition("returns-null"))));

    for (RecordResult record : result.records()) {
      assertThat(record.outcome()).isEqualTo(Outcome.CANT_TELL);
      assertThat(record.limitationCodes()).containsExactly("CHECK_FAILED");
    }
  }

  @Test
  void theSameInputGivesTheSamePayload() {
    Assessment assessment =
        Assessment.of(Snapshot.text("a.txt", "A road link."), word("road"), listed(ROAD_WORDS))
            .withArtifacts(ROAD_WORDS);

    byte[] first = harness.assess(assessment).payload();
    byte[] second = harness.assess(assessment).payload();
    byte[] otherHarness;
    try (EngineHarness again = EngineHarness.forJar(sampleJar)) {
      otherHarness = again.assess(assessment).payload();
    }

    assertThat(second).isEqualTo(first);
    assertThat(otherHarness).isEqualTo(first);
  }

  @Test
  void aJarTheEngineRefusesFailsWithTheEnginesCodes(@TempDir Path dir) {
    Path broken =
        BrokenSamples.all().stream()
            .filter(v -> v.name().equals("definition-bytes-changed"))
            .findFirst()
            .orElseThrow()
            .model()
            .build(dir);

    assertThatThrownBy(() -> EngineHarness.forJar(broken))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("DEFINITION_DIGEST_MISMATCH")
        .hasMessageContaining("definition-bytes-changed.jar");
  }

  @Test
  void aMissingJarNamesTheJarAndThePhaseThatBuildsIt(@TempDir Path dir) {
    Path missing = dir.resolve("off-checks-inspire-tn-0.0.0.jar");

    assertThatThrownBy(() -> EngineHarness.forJar(missing))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining(missing.toString())
        .hasMessageContaining("phase package");
  }
}
