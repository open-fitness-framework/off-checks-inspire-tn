package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * PROJ-9 AC-6, AC-13, AC-14: the derived image is built from the OFE image of the pinned version
 * and adds only the plug-in and the artifacts; the Compose file of the service path runs the runner
 * with the settings of the pinned release and keeps no secret.
 */
class DerivedImageTest {

  private static final Path DOCKERFILE = Path.of("deploy", "derived-image", "Dockerfile");
  private static final Path COMPOSE = Path.of("deploy", "compose.e2e.yml");

  private static List<String> instructions() {
    List<String> lines = new ArrayList<>();
    for (String line : new String(E2e.read(DOCKERFILE), UTF_8).split("\n", -1)) {
      String l = line.strip();
      if (!l.isEmpty() && !l.startsWith("#") && !Character.isWhitespace(line.charAt(0))) {
        lines.add(l);
      }
    }
    return lines;
  }

  @Test
  void theImageIsTheReleasedOfeImageOfThePinnedVersion() {
    String version = E2e.property("ofe.version");
    assertThat(version).matches("\\d+\\.\\d+\\.\\d+").doesNotContain("SNAPSHOT");
    assertThat(instructions())
        .filteredOn(l -> l.startsWith("FROM "))
        .containsExactly("FROM ghcr.io/open-fitness-framework/off-engine:" + version);
  }

  @Test
  void theImageAddsOnlyThePluginAndTheArtifacts() {
    assertThat(instructions())
        .extracting(l -> l.split(" ", 2)[0])
        .containsExactly("FROM", "ARG", "COPY", "COPY", "ENV");
    assertThat(instructions())
        .filteredOn(l -> l.startsWith("COPY "))
        .containsExactly(
            "COPY --chown=root:root ${PLUGIN_JAR} /opt/ofe/plugins/off-checks-inspire-tn.jar",
            "COPY --chown=root:root artifacts/ /opt/ofe/artifacts/");
    assertThat(new String(E2e.read(DOCKERFILE), UTF_8))
        .contains(
            "ENV OFE_PLUGIN_DIR=/opt/ofe/plugins \\\n    OFE_ARTIFACT_DIRS=/opt/ofe/artifacts\n")
        .doesNotContain("USER ")
        .doesNotContain("CMD ")
        .doesNotContain("ENTRYPOINT");
    // BuildKit applies --chmod to the directories COPY creates, which hides the plug-in
    assertThat(instructions()).noneMatch(l -> l.contains("--chmod"));
  }

  @Test
  void theRunnerHasNoNetworkNoSecretsAndAReadOnlyRootFilesystem() {
    String compose = new String(E2e.read(COMPOSE), UTF_8);
    String runner = compose.substring(compose.indexOf("  runner:\n"), compose.indexOf("  ofe:\n"));
    assertThat(runner)
        .contains("command: [\"ofe\", \"runner\"]")
        .contains("user: \"10002:10001\"")
        .contains("network_mode: none")
        .contains("read_only: true")
        .contains("cap_drop: [ALL]")
        .contains("no-new-privileges:true")
        .contains("OFE_CHECK_WORKER_MAX_HEAP: \"536870912\"")
        .contains("- jobs:/var/lib/ofe/jobs")
        .contains("test: [\"CMD\", \"ofe\", \"runner\", \"--probe\"]")
        .doesNotContain("secrets:")
        .doesNotContain("tmpfs");
    String ofe = compose.substring(compose.indexOf("  ofe:\n"), compose.indexOf("\nvolumes:\n"));
    assertThat(ofe)
        .contains("ofe keys generate")
        .contains("exec ofe serve")
        .contains("- jobs:/var/lib/ofe/jobs")
        .contains("OFE_CHECKS_RUNNER: remote")
        .doesNotContain("secrets:");
    assertThat(compose).doesNotContain("PRIVATE KEY").doesNotContain("\"d\":");
  }
}
