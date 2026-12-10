package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * PROJ-11 AC-13: the operator example {@code deploy/compose.yml} as written. The released OFE image
 * of the pinned version, the runner settings off-engine documents, the runner sized by off-engine's
 * rule for one check worker within 2 GiB, read-only plug-in and artifact directories in both
 * services, the signing key as a Compose secret (never generated at start), the allowlist in both
 * services, and {@code example.org} placeholders with a comment for everything else. Started in CI
 * by {@code ComposeExampleIT}.
 */
class ComposeExampleTest {

  private static final Path COMPOSE = Path.of("deploy", "compose.yml");
  private static final Path E2E_COMPOSE = Path.of("deploy", "compose.e2e.yml");
  private static final String COMPOSE_TEXT = new String(E2e.read(COMPOSE), UTF_8);
  private static final String RUNNER =
      COMPOSE_TEXT.substring(
          COMPOSE_TEXT.indexOf("\n  runner:\n"), COMPOSE_TEXT.indexOf("\n  ofe:\n"));
  private static final String OFE =
      COMPOSE_TEXT.substring(
          COMPOSE_TEXT.indexOf("\n  ofe:\n"), COMPOSE_TEXT.indexOf("\nsecrets:\n"));

  private static final long MIB = 1024L * 1024L;

  /** off-engine 0.2.0's allowance per JVM beyond its heap. */
  private static final long OVERHEAD = 150 * MIB;

  @Test
  void bothServicesRunTheReleasedOfeImageOfThePinnedVersion() {
    String image =
        "image: ghcr.io/open-fitness-framework/off-engine:" + E2e.property("ofe.version");
    assertThat(RUNNER).contains(image).contains("command: [\"ofe\", \"runner\"]");
    assertThat(OFE).contains(image).contains("command: [\"ofe\", \"serve\"]");
  }

  @Test
  void theRunnerHasTheSettingsOffEngineDocuments() {
    assertThat(RUNNER)
        .contains("user: \"10002:10001\"")
        .contains("network_mode: none")
        .contains("read_only: true")
        .contains("cap_drop: [ALL]")
        .contains("no-new-privileges:true")
        .contains("- jobs:/var/lib/ofe/jobs")
        .contains("test: [\"CMD\", \"ofe\", \"runner\", \"--probe\"]")
        .contains("mem_limit: 2g")
        .contains("OFE_CHECK_WORKER_MAX_HEAP: \"1073741824\"")
        .contains("-Xmx512m")
        .doesNotContain("secrets:")
        .doesNotContain("tmpfs")
        .doesNotContain("OFE_SIGNING_KEY_FILE")
        .doesNotContain("OFE_ISSUER");
    assertThat(OFE).contains("- jobs:/var/lib/ofe/jobs").contains("OFE_CHECKS_RUNNER: remote");
  }

  /** off-engine's rule for one worker: runner + overhead + worker heap + overhead ≤ container. */
  @Test
  void theRunnerIsSizedForOneCheckWorkerWithinTwoGibibytes() {
    long runnerHeap = number(RUNNER, "-Xmx(\\d+)m") * MIB;
    long workerHeap = number(RUNNER, "OFE_CHECK_WORKER_MAX_HEAP: \"(\\d+)\"");
    long container = number(RUNNER, "mem_limit: (\\d+)g") * 1024 * MIB;
    assertThat(runnerHeap).isEqualTo(512 * MIB);
    assertThat(workerHeap).isEqualTo(1024 * MIB);
    assertThat(container).isEqualTo(2048 * MIB);
    assertThat(runnerHeap + OVERHEAD + workerHeap + OVERHEAD).isLessThanOrEqualTo(container);
    // A second worker (the OFE's built-in checks) would not fit: the file says so
    assertThat(runnerHeap + OVERHEAD + 2 * (workerHeap + OVERHEAD)).isGreaterThan(container);
    assertThat(RUNNER).contains("built-in checks").contains("1.2 GiB");
  }

  /**
   * PROJ-15 AC-5 (revised for OFE 0.3.0): the measured settings. The runner has 2 CPUs and runs at
   * most two statements at once, whatever the host's CPUs. The {@code ofe} service sets no limit of
   * its own: since off-engine 0.3.0 it takes a job's deadline from the runner's settings
   * (off-engine #97). A comment says why.
   */
  @Test
  void theRunnerRunsAtMostTwoStatementsAtOnceAndHasTwoCpus() {
    assertThat(RUNNER).contains("cpus: 2.0").contains("OFE_CHECK_PARALLELISM: \"2\"");
    assertThat(OFE).doesNotContain("OFE_CHECK_PARALLELISM").doesNotContain("cpus:");
    assertThat(COMPOSE_TEXT.split("OFE_CHECK_PARALLELISM:", -1)).hasSize(2);
    assertThat(RUNNER)
        .contains("These are the measured settings")
        .contains("larger checkWorkerMaxHeap and mem_limit");
    assertThat(OFE).contains("from the runner's checkParallelism and checkTimeout");
  }

  @Test
  void thePluginAndArtifactDirectoriesAreReadOnlyInBothServices() {
    for (String service : List.of(RUNNER, OFE)) {
      assertThat(service)
          .contains("OFE_PLUGIN_DIR: /opt/ofe/plugins")
          .contains("OFE_ARTIFACT_DIRS: /opt/ofe/artifacts")
          .contains(
              "- ${OFE_PLUGIN_SOURCE:?set OFE_PLUGIN_SOURCE to the plug-in directory}"
                  + ":/opt/ofe/plugins:ro")
          .contains(
              "- ${OFE_ARTIFACT_SOURCE:?set OFE_ARTIFACT_SOURCE to the artifact directory}"
                  + ":/opt/ofe/artifacts:ro");
    }
  }

  @Test
  void bothServicesHaveTheAllowlist() {
    for (String service : List.of(RUNNER, OFE)) {
      assertThat(service).contains("OFE_PLUGIN_ALLOWLIST: ${OFE_PLUGIN_ALLOWLIST:?");
    }
  }

  @Test
  void theSigningKeyIsAComposeSecretFromAFileAndNeverGenerated() {
    assertThat(OFE)
        .contains("OFE_SIGNING_KEY_FILE: /run/secrets/ofe_signing_key")
        .contains("secrets:\n      - ofe_signing_key")
        .doesNotContain("keys generate");
    assertThat(COMPOSE_TEXT)
        .contains("\nsecrets:\n  ofe_signing_key:\n    file: ${OFE_SIGNING_KEY_SOURCE:?");
  }

  /** Every other setting is an example.org placeholder with a one-line comment before it. */
  @Test
  void theOtherSettingsArePlaceholdersWithAComment() {
    List<String> lines = OFE.lines().toList();
    List<String> placeholders = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i).strip();
      if (line.matches("OFE_(ISSUER|PUBLIC_BASE_URL|GATEWAY_[A-Z_]+): .*")) {
        placeholders.add(line);
        if (line.contains("://")) {
          assertThat(line).as(line).matches(".*https://[a-z.]*example\\.org(/.*)?");
        }
        String previous = lines.get(i - 1).strip();
        String before = lines.get(i - 2).strip();
        assertThat(previous.startsWith("# Placeholder:") || before.startsWith("# Placeholder:"))
            .as("a placeholder comment before " + line)
            .isTrue();
      }
    }
    assertThat(placeholders).hasSizeGreaterThanOrEqualTo(5);
  }

  @Test
  void theFileHoldsNoSecretValue() {
    assertThat(COMPOSE_TEXT)
        .doesNotContain("PRIVATE KEY")
        .doesNotContain("\"d\":")
        .doesNotContainPattern("sha-256:[0-9a-f]{64}")
        .doesNotContainPattern("(?i)token:\\s*\\S");
  }

  /** The service path's Compose file no longer counts a built-in worker for the example profile. */
  @Test
  void theServicePathCommentCountsOneWorkerForTheExampleProfile() {
    String e2e = new String(E2e.read(E2E_COMPOSE), UTF_8);
    assertThat(e2e)
        .doesNotContain("one check worker each for the\n    # built-in checks and for this plug-in")
        .contains("one check worker per Java source a job uses");
  }

  private static long number(String text, String regex) {
    Matcher m = Pattern.compile(regex).matcher(text);
    assertThat(m.find()).as(regex).isTrue();
    return Long.parseLong(m.group(1));
  }
}
