package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.canon.Jcs;
import org.openfitnessframework.off.core.jose.VerifiedReport;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionRecord;
import org.openfitnessframework.off.core.model.FitnessDecision;
import org.openfitnessframework.off.core.model.FitnessProfile;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.Requirement;
import org.openfitnessframework.off.core.model.RequirementOutcome;
import org.openfitnessframework.off.core.model.RequirementResult;

/**
 * PROJ-9 AC-7 to AC-12: the CLI path with the released {@code ofe} JAR as a separate process, in
 * every {@code ./mvnw verify}. Asserts only on {@code --json} output and exit codes (EC-1).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CliPathIT {

  private static final Path MANIFEST =
      Path.of("src", "main", "resources", "META-INF", "ofe", "plugin-manifest.json");

  private CliRun cli;
  private Reports reports;
  private ArtifactRef method;

  @BeforeAll
  void prepare(@TempDir Path work) {
    cli = new CliRun(work);
    reports = Reports.fromJwks(cli.jwks());
    method = cli.ofe().method();
  }

  static Stream<E2e.Fixture> fixtures() {
    return E2e.ALL.stream();
  }

  private static JsonValue member(JsonValue object, String name) {
    return Objects.requireNonNull(((JsonObject) object).members().get(name), name);
  }

  private static String text(JsonValue object, String name) {
    return ((JsonString) member(object, name)).value();
  }

  private static String jcs(JsonValue value) {
    return new String(Jcs.write(value).value(), UTF_8);
  }

  @Test
  void checksListJsonListsTheFourChecksAsInTheManifestAndTheJarDigest() {
    Ofe.Exit exit =
        cli.ofe().run("checks", "list", "--plugin-dir", cli.plugins().toString(), "--json").ok();
    JsonValue listed = OffJson.parse(exit.stdout().strip().getBytes(UTF_8)).value();
    String jarName = String.valueOf(cli.pluginJar().getFileName());
    String jarSha256 = Digests.sha256(E2e.read(cli.pluginJar())).value();

    Map<String, String> fromList = new TreeMap<>();
    for (JsonValue check : ((JsonArray) member(listed, "checks")).elements()) {
      if (!text(check, "source").equals("plug-in")) {
        continue;
      }
      assertThat(text(check, "jar")).isEqualTo(jarName);
      assertThat(text(member(check, "jarDigest"), "algorithm")).isEqualTo("sha-256");
      assertThat(text(member(check, "jarDigest"), "value")).isEqualTo(jarSha256);
      fromList.put(
          text(check, "id"), text(check, "version") + " " + jcs(member(check, "definitions")));
    }

    Map<String, String> fromManifest = new TreeMap<>();
    JsonValue manifest = OffJson.parse(E2e.read(MANIFEST)).value();
    String version = E2e.property("plugin.version");
    for (JsonValue check : ((JsonArray) member(manifest, "checks")).elements()) {
      List<JsonValue> definitions = new ArrayList<>();
      ((JsonArray) member(check, "definitions"))
          .elements()
          .forEach(d -> definitions.add(member(d, "definition")));
      assertThat(text(check, "version")).isEqualTo(version);
      fromManifest.put(
          text(check, "id"), text(check, "version") + " " + jcs(new JsonArray(definitions)));
    }
    assertThat(fromList).hasSize(4).isEqualTo(fromManifest);
  }

  @Test
  void checksListVerifyAcceptsThePlugin() {
    cli.ofe().run("checks", "list", "--verify", "--plugin-dir", cli.plugins().toString()).ok();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fixtures")
  void eachFixtureGivesASignedReportThatVerifiesAndEvaluatesAsExpected(E2e.Fixture fixture) {
    byte[] jws = cli.assess(fixture).jws();
    VerifiedReport verified = reports.verify(jws);
    assertRecordPerRequirement(verified);
    if (fixture.name().equals("dangling-node")) {
      AssertionRecord topology = verified.credential().offReport().assertions().get(4);
      assertThat(Objects.requireNonNull(topology.result()).outcome()).isEqualTo(Outcome.PASSED);
      assertThat(String.join("\n", topology.limitations())).contains("LINKS_NOT_ASSESSABLE");
    }
    assertDecision(reports.evaluate(jws, verified, method), fixture);
  }

  /** One record per requirement, in profile order, with the requirement's statement (AC-9). */
  static void assertRecordPerRequirement(VerifiedReport verified) {
    FitnessProfile profile = FitnessProfile.read(E2e.profileBytes()).value();
    List<AssertionRecord> records = verified.credential().offReport().assertions();
    assertThat(records).hasSize(profile.requirements().size());
    for (int i = 0; i < records.size(); i++) {
      Requirement requirement = profile.requirements().get(i);
      assertThat(records.get(i).definition())
          .as(requirement.id())
          .isEqualTo(requirement.statement().definition());
      assertThat(
              Jcs.parametersEqual(
                  records.get(i).parameters(), requirement.statement().parameters()))
          .as(requirement.id())
          .isTrue();
    }
  }

  /** The decision and the unmet requirement of AC-5 (AC-11). */
  static void assertDecision(FitnessDecision decision, E2e.Fixture fixture) {
    Map<String, RequirementOutcome> outcomes = new TreeMap<>();
    for (RequirementResult result : decision.requirementResults()) {
      outcomes.put(result.id(), result.outcome());
    }
    Map<String, RequirementOutcome> expected = new TreeMap<>();
    for (String requirement : E2e.REQUIREMENTS) {
      expected.put(
          requirement,
          requirement.equals(fixture.unmet()) ? RequirementOutcome.FAIL : RequirementOutcome.PASS);
    }
    assertThat(outcomes).as(decision.requirementResults().toString()).isEqualTo(expected);
    assertThat(decision.result()).isEqualTo(fixture.decision());
  }
}
