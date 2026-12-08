package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.e2e.TestHttps;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.core.json.JsonObject;

/**
 * PROJ-15 AC-1: the parts of the runner layout that need no Docker: the job's order (the four
 * statements on the dataset as a file list of https URLs), the lookup of the runner container's
 * cgroup and its memory and OOM-kill figures. The layout itself runs in {@code scripts/performance}
 * (CI job "Service path (Docker)").
 */
class RunnerLayoutRunTest {

  @TempDir Path dir;

  @Test
  void theOrderNamesEveryFileOfTheDatasetAndTheFourStatements() throws Exception {
    Recorded recorded = Datasets.load().get(Size.SMALL, Variant.DEFECTS);
    StatementsFile statements = StatementsFile.load(StatementsFile.SOURCE, Path.of("artifacts"));
    Path data = Files.createDirectories(dir.resolve("data"));
    try (TestHttps server =
        TestHttps.directory(Files.createDirectories(dir.resolve("tls")), "/data", data)) {
      String order = RunnerLayoutRun.order(recorded, statements, server);
      JsonObject json = JsonTree.parse(order.getBytes(StandardCharsets.UTF_8), "order");
      assertThat(JsonTree.string(json, "/format"))
          .isEqualTo("https://open-fitness-framework.org/ofe/order/v1");
      assertThat(JsonTree.array(json, "/snapshot/location/files")).hasSize(recorded.files().size());
      String first = recorded.files().get(0).name();
      assertThat(JsonTree.string(json, "/snapshot/location/files/0/path")).isEqualTo(first);
      assertThat(JsonTree.string(json, "/snapshot/location/files/0/url"))
          .startsWith("https://localhost:")
          .endsWith("/data/" + first);
      assertThat(JsonTree.string(json, "/snapshot/snapshotId")).endsWith("/small-defects");
      assertThat(JsonTree.array(json, "/statements")).hasSize(4);
      for (int i = 0; i < 4; i++) {
        assertThat(JsonTree.string(json, "/statements/" + i + "/id"))
            .isEqualTo(StatementsFile.NAMES.get(i));
        assertThat(JsonTree.string(json, "/statements/" + i + "/definition/id"))
            .isEqualTo(statements.statements().get(i).statement().definition().id());
      }
      assertThat(JsonTree.at(json, "/profile")).isEmpty();
    }
  }

  @Test
  void theRunnersCgroupIsFoundByItsContainerIdAndSampled() throws Exception {
    String id = "0123456789abcdef".repeat(4);
    Path scope = Files.createDirectories(dir.resolve("system.slice/docker-" + id + ".scope"));
    Files.createDirectories(dir.resolve("system.slice/docker-other.scope"));
    Files.writeString(scope.resolve("memory.current"), "300000000\n", StandardCharsets.US_ASCII);
    Files.writeString(
        scope.resolve("memory.stat"), "anon 1\nfile 100000000\n", StandardCharsets.US_ASCII);
    Files.writeString(
        scope.resolve("memory.events"),
        "low 0\nhigh 0\nmax 3\noom 1\noom_kill 1\n",
        StandardCharsets.US_ASCII);
    Files.writeString(scope.resolve("memory.max"), "2147483648\n", StandardCharsets.US_ASCII);

    assertThat(RunnerLayoutRun.cgroup(dir, id)).hasValue(scope);
    assertThat(RunnerLayoutRun.cgroup(dir, "fedcba9876543210".repeat(4))).isEmpty();
    assertThat(RunnerLayoutRun.cgroup(dir, "")).isEmpty();
    assertThat(MemorySampler.current(scope)).isEqualTo(200_000_000L);

    MemorySampler sampler = MemorySampler.start(null, scope);
    sampler.stop();
    assertThat(sampler.oomKills()).hasValue(1L);
    assertThat(sampler.figures())
        .containsEntry("peakBytes", 200_000_000L)
        .containsEntry("peakWithCacheBytes", 300_000_000L)
        .containsEntry("memoryLimitBytes", 2147483648L)
        .containsEntry("oomKills", 1L);
  }

  @Test
  void withoutACgroupNothingIsSampled() {
    MemorySampler sampler = MemorySampler.start(null, dir.resolve("none"));
    sampler.stop();
    assertThat(sampler.available()).isFalse();
    assertThat(MemorySampler.current(dir.resolve("none"))).isEqualTo(-1);
    assertThat(sampler.figures()).containsEntry("source", "none").containsEntry("peakBytes", -1L);
  }
}
