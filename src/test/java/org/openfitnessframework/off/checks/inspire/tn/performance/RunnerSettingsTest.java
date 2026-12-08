package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * PROJ-15 AC-2, AC-3: the runner settings in effect, read back from {@code docker compose config}.
 */
class RunnerSettingsTest {

  @Test
  void readsTheSettingsOfBothServices() {
    String config =
        """
        {"name": "p", "services": {
          "runner": {"image": "ghcr.io/open-fitness-framework/off-engine:0.2.0", "cpus": 2,
            "mem_limit": "2147483648",
            "environment": {"JAVA_OPTS": "-Xmx512m -XX:+ExitOnOutOfMemoryError",
              "OFE_CHECK_WORKER_MAX_HEAP": "1073741824", "OFE_CHECK_PARALLELISM": "2"}},
          "ofe": {"environment": {"OFE_CHECK_PARALLELISM": "2"}}}}
        """;
    RunnerSettings s =
        RunnerSettings.of(JsonTree.parse(config.getBytes(StandardCharsets.UTF_8), "config"));
    assertThat(s)
        .isEqualTo(
            new RunnerSettings(
                "ghcr.io/open-fitness-framework/off-engine:0.2.0",
                "2",
                2147483648L,
                536870912L,
                1073741824L,
                "2",
                "2"));
  }

  @Test
  void missingSettingsAreNamedAsSuch() {
    RunnerSettings s =
        RunnerSettings.of(
            JsonTree.parse(
                "{\"services\": {\"runner\": {\"cpus\": \"1.5\", \"mem_limit\": \"3g\"}}}"
                    .getBytes(StandardCharsets.UTF_8),
                "config"));
    assertThat(s.cpus()).isEqualTo("1.5");
    assertThat(s.memoryBytes()).isEqualTo(3L << 30);
    assertThat(s.runnerHeapBytes()).isEqualTo(-1);
    assertThat(s.workerMaxHeapBytes()).isEqualTo(-1);
    assertThat(s.runnerParallelism()).isEqualTo("CPUs");
    assertThat(s.ofeParallelism()).isEqualTo("CPUs");
  }

  @Test
  void theLastXmxCounts() {
    assertThat(RunnerSettings.heap("-Xmx1g -Xmx768m")).isEqualTo(768L << 20);
    assertThat(RunnerSettings.heap("-XX:MaxRAMPercentage=75")).isEqualTo(-1);
    assertThat(RunnerSettings.bytes("not a size")).isEqualTo(-1);
  }
}
