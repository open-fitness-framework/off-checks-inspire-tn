package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PROJ-10 AC-11 to AC-15, EC-3, EC-5, EC-7, PROJ-15 AC-3, AC-4, AC-8, AC-10, AC-13, EC-1, EC-2,
 * EC-4 to EC-6 and PROJ-16 AC-4 to AC-8, EC-1 to EC-4: the summary and results of a run from its
 * step files. The containers themselves only run on a machine with Docker; these step files stand
 * in for them.
 */
class ReportTest {

  @TempDir Path out;

  private static final String GENERATE =
      """
      {"size": "full", "variant": "%s", "seed": 20261208, "links": 1000000, "files": 97,
       "bytes": 5050915483, "objectTotal": 5850001, "generationSeconds": 41.5,
       "digestSeconds": 9.1, "digestCheck": "passed", "problems": []}
      """;

  private static String assess(
      String variant, double schemaSeconds, String budget, String problems) {
    return """
    {"size": "full", "variant": "%s", "jvm": {"cpus": 2, "maxHeapBytes": 1610612736},
     "parallelism": 2, "checkTimeoutSeconds": 600, "wallSeconds": 512.3,
     "checks": [
       {"name": "schema", "title": "XML schema conformity", "durationSeconds": %s,
        "budget": "%s", "result": "earl:passed", "limitations": []},
       {"name": "codelist", "title": "Codelist conformance", "durationSeconds": 80.2,
        "budget": "within", "result": "completed with value 1", "limitations": []}],
     "counts": [{"statement": "codelist", "label": "invalid coded values",
                 "pointer": "/counts/invalidValues", "planted": 4000, "reported": 4000,
                 "ok": true}],
     "problems": [%s],
     "memory": {"source": "cgroup v2", "samples": 2500, "peakBytes": 1288490188,
                "peakWithCacheBytes": 2147483648, "memoryLimitBytes": 2147483648,
                "cpuLimit": "2"},
     "liveHeap": {"peakBytes": 644245094, "fullCollections": 18, "requestedFullCollections": 16,
                  "collections": 900, "collectors": ["G1 Old Generation", "G1 Young Generation"],
                  "maxHeapBytes": 1610612736, "requestedPauseSeconds": 9.25,
                  "minimumIntervalSeconds": 1.0, "method": "full"}}
    """
        .formatted(variant, schemaSeconds, budget, problems);
  }

  private static String runner(String variant, String status, String result, String problems) {
    return """
    {"size": "full", "variant": "%s",
     "settings": {"image": "ghcr.io/open-fitness-framework/off-engine:0.2.0", "cpus": "2",
                  "memoryBytes": 2147483648, "runnerHeapBytes": 536870912,
                  "workerMaxHeapBytes": 1073741824, "runnerParallelism": "2",
                  "ofeParallelism": "2"},
     "memory": {"source": "cgroup v2", "samples": 3000, "peakBytes": 1503238553,
                "peakWithCacheBytes": 2147483648, "idleBytes": 268435456, "oomKills": 0},
     "job": {"status": "%s", "seconds": 401.5, "clientSeconds": 402.0},
     "log": {"ofeVersion": "0.2.0",
             "download": {"files": 97, "bytes": 5050915483, "seconds": 38.2, "failures": []},
             "workerStarts": [{"source": "plug-in off-checks-inspire-tn.jar", "seconds": 1.8}]},
     "checks": [
       {"name": "schema", "title": "XML schema conformity", "durationSeconds": 170.0,
        "budget": "within", "result": "%s", "limitations": []},
       {"name": "codelist", "title": "Codelist conformance", "durationSeconds": 90.0,
        "budget": "within", "result": "completed with value 1", "limitations": []}],
     "counts": [{"statement": "codelist", "label": "invalid coded values",
                 "pointer": "/counts/invalidValues", "planted": 4000, "reported": 4000,
                 "ok": true}],
     "problems": [%s]}
    """
        .formatted(variant, status, result, problems);
  }

  private static final String SERVICES =
      "{\"started\": true, \"oomKilled\": false, \"restarts\": 0, \"helperExitCode\": 0}";

  @BeforeEach
  void github() throws Exception {
    write(
        "run.json",
        """
        {"kind": "github", "commit": "abc123", "ref": "main", "size": "full",
         "runner": {"cpus": 4, "memoryBytes": 16766976000, "os": "Ubuntu 24.04"},
         "limits": {"cpus": "2", "memory": "2g", "jvm": "-XX:MaxRAMPercentage=75"},
         "runnerLayout": "run"}
        """);
  }

  private void runnerLayout(String variant, @Nullable String runner, String services)
      throws Exception {
    if (runner != null) {
      write(variant + "-runner.json", runner);
    }
    write(variant + "-runner-container.json", services);
  }

  private void bothLayoutsPass() throws Exception {
    variant(
        "valid", assess("valid", 241.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    runnerLayout("valid", runner("valid", "succeeded", "earl:passed", ""), SERVICES);
    runnerLayout("defects", runner("defects", "succeeded", "earl:failed", ""), SERVICES);
  }

  private void write(String name, String text) throws Exception {
    Files.writeString(out.resolve(name), text, StandardCharsets.UTF_8);
  }

  /** The worker heap of the example deploy/compose.yml: 1 GiB, budget 0.8 GiB. */
  private static WorkerHeap example() throws Exception {
    return WorkerHeap.read(Path.of("deploy", "compose.yml"));
  }

  private String summary() throws Exception {
    return Files.readString(out.resolve("summary.md"), StandardCharsets.UTF_8);
  }

  private void variant(String variant, @Nullable String assess, String container) throws Exception {
    write(variant + "-generate.json", GENERATE.formatted(variant));
    if (assess != null) {
      write(variant + "-assess.json", assess);
    }
    write(variant + "-container.json", container);
    if (!Files.exists(out.resolve(variant + "-runner.json"))) {
      runnerLayout(
          variant,
          runner(variant, "succeeded", variant.equals("valid") ? "earl:passed" : "earl:failed", ""),
          SERVICES);
    }
  }

  @Test
  void aRunWithinBudgetPasses() throws Exception {
    variant(
        "valid", assess("valid", 241.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains("passed ✅", "`abc123` (main)", "GitHub-hosted runner, 4 CPUs")
        .contains("| XML schema conformity | 4 min 1 s | ✅ within | earl:passed |")
        .contains(
            "Peak live heap (what the checks keep alive): 0.60 GiB ✅ within (budget 0.80 GiB: 80"
                + " % of `checkWorkerMaxHeap` 1.00 GiB; JVM heap limit 1.50 GiB; 18 full"
                + " collections, 16 requested by the measurement, 9.3 s of their pauses)")
        .contains(
            "Container peak memory without page cache (includes the JVM's committed heap): 1.20"
                + " GiB, shown, not judged (with page cache: 2.00 GiB")
        .contains(
            "in-process: peak live heap ≤ 0.80 GiB (80 % of `checkWorkerMaxHeap` 1.00 GiB,"
                + " OFE_CHECK_WORKER_MAX_HEAP of deploy/compose.yml), the container peak is shown,"
                + " not judged; runner layout: container peak memory ≤ 1.6 GiB (80 % of 2 GiB)")
        .contains("| codelist | invalid coded values | 4,000 | 4,000 | ✅ |")
        .doesNotContain("Local run");
    String results = Files.readString(out.resolve("results.json"), StandardCharsets.UTF_8);
    assertThat(results)
        .contains("\"verdict\": \"passed\"")
        .contains("\"label\": \"Peak live heap (what the checks keep alive)\"")
        .contains("\"peakBytes\": 644245094", "\"budgetBytes\": 858993459")
        .contains("\"workerMaxHeapBytes\": 1073741824", "\"heapLimitBytes\": 1610612736")
        .contains("\"budget\": \"within\"", "\"budget\": \"not judged\"")
        .contains(
            "\"label\": \"Container peak memory without page cache (includes the JVM's committed"
                + " heap)\"");
  }

  @Test
  void overBudgetIsMarkedButDoesNotFail() throws Exception {
    variant(
        "valid",
        assess("valid", 412.0, "over budget", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", "")
            .replace("1288490188", "1900000000")
            .replace("644245094", "966367641"),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains("⚠️ over budget")
        .contains("Peak live heap (what the checks keep alive): 0.90 GiB ⚠️ over budget")
        .contains(
            "Container peak memory without page cache (includes the JVM's committed heap): 1.77"
                + " GiB, shown, not judged");
  }

  /**
   * PROJ-16 AC-5: the in-process container peak is shown without a mark, whatever its size, and the
   * live heap within its budget leaves the run passed.
   */
  @Test
  void theInProcessContainerPeakIsNeverMarked() throws Exception {
    variant(
        "valid",
        assess("valid", 241.0, "within", "").replace("1288490188", "1728724336"),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", "").replace("1288490188", "1728724336"),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains(
            "Container peak memory without page cache (includes the JVM's committed heap): 1.61"
                + " GiB, shown, not judged")
        .contains(
            "| Container peak memory without page cache (includes the JVM's committed heap) |"
                + " 1.61 GiB | 1.40 GiB ✅ within |")
        .doesNotContain("1.61 GiB ⚠️", "1.61 GiB ✅");
  }

  /** PROJ-16 AC-6: the runner layout's container peak keeps its 1.6 GiB budget and mark. */
  @Test
  void theRunnerLayoutKeepsItsContainerBudget() throws Exception {
    bothLayoutsPass();
    runnerLayout(
        "valid",
        runner("valid", "succeeded", "earl:passed", "").replace("1503238553", "1803238553"),
        SERVICES);
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains(
            "| Container peak memory without page cache (includes the JVM's committed heap) |"
                + " 1.20 GiB | 1.68 GiB ⚠️ over budget |");
    String results = Files.readString(out.resolve("results.json"), StandardCharsets.UTF_8);
    assertThat(results).contains("\"memoryBudget\": \"over budget\"");
  }

  /** PROJ-16 EC-1: no full collection: "not measured" with the reason, no mark, run judged. */
  @Test
  void aLiveHeapNotMeasuredIsShownWithTheReason() throws Exception {
    String none =
        "\"liveHeap\": {\"peakBytes\": -1, \"fullCollections\": 0, \"collections\": 3,"
            + " \"maxHeapBytes\": 1610612736, \"reason\": \"no full garbage collection happened"
            + " during the assessment\"}}";
    variant(
        "valid",
        assess("valid", 241.0, "within", "").replaceAll("(?s)\"liveHeap\": \\{.*\\}\\}", none),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains(
            "Peak live heap (what the checks keep alive): not measured: no full garbage"
                + " collection happened during the assessment (budget 0.80 GiB")
        .contains(
            "| Peak live heap (what the checks keep alive) | not measured: no full garbage"
                + " collection happened during the assessment | not measurable (fixed worker JVM) |");
    String results = Files.readString(out.resolve("results.json"), StandardCharsets.UTF_8);
    assertThat(results).contains("\"budget\": \"not measured\"");
  }

  /**
   * PROJ-16 EC-3: another worker heap in deploy/compose.yml moves the budget; the summary names it.
   */
  @Test
  void theBudgetFollowsTheWorkerHeapOfTheComposeFile() throws Exception {
    bothLayoutsPass();
    WorkerHeap two =
        WorkerHeap.parse(
            java.util.List.of(
                "services:",
                "  runner:",
                "    environment:",
                "      OFE_CHECK_WORKER_MAX_HEAP: \"2g\""));
    assertThat(Report.write(out, two)).isTrue();
    assertThat(summary())
        .contains("peak live heap ≤ 1.60 GiB (80 % of `checkWorkerMaxHeap` 2.00 GiB,")
        .contains("0.60 GiB ✅ within (budget 1.60 GiB: 80 % of `checkWorkerMaxHeap` 2.00 GiB;");
  }

  /** PROJ-16 EC-4: the JVM out of memory: the run fails and still shows the live heap so far. */
  @Test
  void aJvmOutOfMemoryStillShowsThePeakLiveHeapMeasuredUntilThen() throws Exception {
    variant("valid", null, "{\"exitCode\": 3, \"oomKilled\": false}");
    write(
        "valid-live-heap.json",
        "{\"peakBytes\": 1395864371, \"fullCollections\": 7, \"requestedFullCollections\": 5,"
            + " \"maxHeapBytes\": 1610612736}");
    assertThat(Report.write(out, example())).isFalse();
    assertThat(summary())
        .contains("the JVM ran out of memory while assessing the valid dataset")
        .contains(
            "Peak live heap (what the checks keep alive): 1.30 GiB ⚠️ over budget (budget 0.80"
                + " GiB: 80 % of `checkWorkerMaxHeap` 1.00 GiB; JVM heap limit 1.50 GiB; 7 full"
                + " collections, 5 requested by the measurement)");
  }

  @Test
  void aKillDuringTheDefectVariantFailsAndNamesIt() throws Exception {
    variant(
        "valid", assess("valid", 241.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant("defects", null, "{\"exitCode\": 137, \"oomKilled\": true}");
    write("defects-memory.json", "{\"peakBytes\": 2100000000, \"peakWithCacheBytes\": 2147483648}");
    assertThat(Report.write(out, example())).isFalse();
    assertThat(summary())
        .contains("failed ❌")
        .contains(
            "defect variant: the container was killed for memory (2 GiB limit) while assessing the defect variant")
        .contains(
            "Container peak memory without page cache (includes the JVM's committed heap): 1.96"
                + " GiB, shown, not judged");
  }

  @Test
  void aJvmOutOfMemoryFails() throws Exception {
    variant("valid", null, "{\"exitCode\": 3, \"oomKilled\": false}");
    assertThat(Report.write(out)).isFalse();
    assertThat(summary()).contains("the JVM ran out of memory while assessing the valid dataset");
  }

  @Test
  void wrongResultsAndTimeoutsFail() throws Exception {
    variant(
        "valid",
        assess(
            "valid",
            600.0,
            "timed out",
            "\"schema: CHECK_TIMEOUT, the OFE's check timeout passed\""),
        "{\"exitCode\": 1, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out)).isFalse();
    assertThat(summary()).contains("❌ timed out", "valid dataset: schema: CHECK_TIMEOUT");
  }

  @Test
  void aDigestMismatchStopsTheRun() throws Exception {
    write(
        "valid-generate.json",
        GENERATE
            .formatted("valid")
            .replace("\"passed\"", "\"failed (1 files)\"")
            .replace(
                "\"problems\": []", "\"problems\": [\"road-links-r03.gml: SHA-256 1 differs\"]"));
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("❌ failed (1 files)", "valid dataset: road-links-r03.gml: SHA-256 1 differs")
        .contains("defect variant: not generated");
  }

  @Test
  void aLocalRunIsMarked() throws Exception {
    write(
        "run.json",
        "{\"kind\": \"local\", \"commit\": \"abc\", \"size\": \"scaled\", \"runner\": {\"cpus\": 8,"
            + " \"memoryBytes\": 8589934592}}");
    variant(
        "valid", assess("valid", 24.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 25.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out)).isTrue();
    assertThat(summary())
        .contains("> **Local run** on 8 CPUs and 8.00 GiB for Docker")
        .contains("only a run on a GitHub-hosted runner checks the budget");
  }

  @Test
  void bothLayoutsAreShownSideBySide() throws Exception {
    bothLayoutsPass();
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains("| Dataset | full, seed 20261208 |")
        .contains("| OFE (runner layout) | 0.2.0 |")
        .contains("#### In-process layout", "#### Runner layout")
        .contains("| | In-process layout | Runner layout |")
        .contains(
            "| Settings | 2 CPUs, JVM heap 1.50 GiB, 2 statements at once | 2 CPUs, container 2.00"
                + " GiB, runner heap 0.50 GiB, checkWorkerMaxHeap 1.00 GiB, 2 statements at once"
                + " (ofe: 2) |")
        .contains("| Download | – | 38.2 s, 97 files, 5.05 GB |")
        .contains("| Check worker start | – | 1.8 s (plug-in off-checks-inspire-tn.jar) |")
        .contains(
            "| Total | 8 min 32 s (assessment) | 6 min 42 s (job, submission to issued report) |")
        .contains(
            "| XML schema conformity | 4 min 1 s ✅ within · earl:passed | 2 min 50 s ✅ within ·"
                + " earl:passed |")
        .contains("| Memory before the job (runner idle) | – | 0.25 GiB |")
        .contains(
            "| Peak live heap (what the checks keep alive) | 0.60 GiB ✅ within | not measurable"
                + " (fixed worker JVM) |")
        .contains(
            "| Container peak memory without page cache (includes the JVM's committed heap) |"
                + " 1.20 GiB | 1.40 GiB ✅ within |")
        .contains("| codelist | invalid coded values | 4,000 | 4,000 | ✅ |")
        .doesNotContain("Runner layout skipped")
        .doesNotContain("not judged at this size");
    String results = Files.readString(out.resolve("results.json"), StandardCharsets.UTF_8);
    assertThat(results)
        .contains("\"runnerLayout\"", "\"verdictBothLayouts\": \"passed\"")
        .contains("\"memoryBudget\": \"within\"");
  }

  @Test
  void aWorkerOutOfMemoryInTheDefectVariantFailsAndNamesLayoutVariantAndStatement()
      throws Exception {
    bothLayoutsPass();
    runnerLayout(
        "defects",
        runner(
                "defects",
                "succeeded",
                "error",
                "\"reference: CHECK_FAILED, the check threw or broke the SPI\"")
            .replace("\"limitations\": []}],", "\"limitations\": [\"CHECK_FAILED\"]}],"),
        SERVICES);
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("failed ❌")
        .contains("runner layout, defect variant: reference: CHECK_FAILED")
        .contains("(CHECK_FAILED)");
  }

  @Test
  void aRunnerFailedJobFails() throws Exception {
    bothLayoutsPass();
    runnerLayout(
        "valid",
        runner(
                "valid",
                "failed",
                "no record",
                "\"the job ended failed with RUNNER_FAILED; no check results to judge\"")
            .replace(
                "\"status\": \"failed\",", "\"status\": \"failed\", \"code\": \"RUNNER_FAILED\","),
        SERVICES);
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("runner layout, valid dataset: the job ended failed with RUNNER_FAILED")
        .contains("job failed RUNNER_FAILED");
  }

  @Test
  void aRunnerContainerKilledForMemoryFails() throws Exception {
    bothLayoutsPass();
    runnerLayout(
        "valid",
        runner("valid", "succeeded", "earl:passed", ""),
        "{\"started\": true, \"oomKilled\": true, \"restarts\": 1}");
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("runner layout, valid dataset: the runner container was killed for memory")
        .contains("runner layout, valid dataset: the runner container restarted 1 times");
  }

  @Test
  void servicesThatDoNotStartFail() throws Exception {
    bothLayoutsPass();
    Files.delete(out.resolve("valid-runner.json"));
    runnerLayout("valid", null, "{\"started\": false, \"helperExitCode\": 1}");
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains(
            "runner layout, valid dataset: the services of deploy/compose.yml did not become");
  }

  @Test
  void aMissingRunnerResultFails() throws Exception {
    bothLayoutsPass();
    Files.delete(out.resolve("defects-runner.json"));
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("runner layout, defect variant: the runner layout ended without results");
  }

  @Test
  void theInProcessFailureStillShowsTheRunnerLayout() throws Exception {
    bothLayoutsPass();
    write(
        "valid-assess.json",
        assess(
            "valid", 241.0, "within", "\"topology: outcome earl:failed, expected earl:passed\""));
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("in-process layout, valid dataset: topology: outcome earl:failed")
        .contains("| Download | – | 38.2 s, 97 files, 5.05 GB |")
        .doesNotContain("runner layout, valid dataset");
  }

  @Test
  void theRunnerLayoutIsSkippedOnDockerDesktop() throws Exception {
    write(
        "run.json",
        "{\"kind\": \"local\", \"commit\": \"abc\", \"size\": \"small\", \"runner\": {\"cpus\": 8,"
            + " \"memoryBytes\": 8589934592}, \"runnerLayout\": \"Docker Desktop has no host"
            + " networking for the loopback gateway and data server; only the in-process layout"
            + " ran\"}");
    variant(
        "valid", assess("valid", 24.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 25.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    Files.delete(out.resolve("valid-runner.json"));
    Files.delete(out.resolve("defects-runner.json"));
    assertThat(Report.write(out)).isTrue();
    assertThat(summary())
        .contains(
            "> **Runner layout skipped:** Docker Desktop has no host networking for the loopback"
                + " gateway and data server; only the in-process layout ran")
        .contains("| Layouts | in-process only |")
        .doesNotContain("#### Runner layout");
  }

  @Test
  void theSmallSizeSaysTimesAndMemoryAreNotJudged() throws Exception {
    write(
        "run.json",
        "{\"kind\": \"github\", \"commit\": \"abc\", \"size\": \"small\", \"runnerLayout\":"
            + " \"run\"}");
    bothLayoutsPass();
    assertThat(Report.write(out, example())).isTrue();
    assertThat(summary())
        .contains("> **Size small:** times and memory are not judged at this size")
        .contains("Peak live heap (what the checks keep alive): 0.60 GiB not judged (budget")
        .contains("| Peak live heap (what the checks keep alive) | 0.60 GiB not judged |")
        .contains("#### Runner layout");
    String results = Files.readString(out.resolve("results.json"), StandardCharsets.UTF_8);
    assertThat(results).contains("\"budget\": \"not judged\"");
  }
}
