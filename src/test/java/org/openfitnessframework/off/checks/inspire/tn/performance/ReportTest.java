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
 * PROJ-10 AC-11 to AC-15, EC-3, EC-5, EC-7: the summary and results of a run from its step files.
 * The container itself only runs on a machine with Docker; these step files stand in for it.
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
                "cpuLimit": "2"}}
    """
        .formatted(variant, schemaSeconds, budget, problems);
  }

  @BeforeEach
  void github() throws Exception {
    write(
        "run.json",
        """
        {"kind": "github", "commit": "abc123", "ref": "main", "size": "full",
         "runner": {"cpus": 4, "memoryBytes": 16766976000, "os": "Ubuntu 24.04"},
         "limits": {"cpus": "2", "memory": "2g", "jvm": "-XX:MaxRAMPercentage=75"}}
        """);
  }

  private void write(String name, String text) throws Exception {
    Files.writeString(out.resolve(name), text, StandardCharsets.UTF_8);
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
  }

  @Test
  void aRunWithinBudgetPasses() throws Exception {
    variant(
        "valid", assess("valid", 241.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out)).isTrue();
    assertThat(summary())
        .contains("passed ✅", "`abc123` (main)", "GitHub-hosted runner, 4 CPUs")
        .contains("| XML schema conformity | 4 min 1 s | ✅ within | earl:passed |")
        .contains("Peak memory: 1.20 GiB ✅ within")
        .contains("| codelist | invalid coded values | 4,000 | 4,000 | ✅ |")
        .doesNotContain("Local run");
    String results = Files.readString(out.resolve("results.json"), StandardCharsets.UTF_8);
    assertThat(results).contains("\"verdict\": \"passed\"", "\"budgetBytes\": 1717986918");
  }

  @Test
  void overBudgetIsMarkedButDoesNotFail() throws Exception {
    variant(
        "valid",
        assess("valid", 412.0, "over budget", ""),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    variant(
        "defects",
        assess("defects", 250.0, "within", "").replace("1288490188", "1900000000"),
        "{\"exitCode\": 0, \"oomKilled\": false}");
    assertThat(Report.write(out)).isTrue();
    assertThat(summary()).contains("⚠️ over budget", "Peak memory: 1.77 GiB ⚠️ over budget");
  }

  @Test
  void aKillDuringTheDefectVariantFailsAndNamesIt() throws Exception {
    variant(
        "valid", assess("valid", 241.0, "within", ""), "{\"exitCode\": 0, \"oomKilled\": false}");
    variant("defects", null, "{\"exitCode\": 137, \"oomKilled\": true}");
    write("defects-memory.json", "{\"peakBytes\": 2100000000, \"peakWithCacheBytes\": 2147483648}");
    assertThat(Report.write(out)).isFalse();
    assertThat(summary())
        .contains("failed ❌")
        .contains(
            "defect variant: the container was killed for memory (2 GiB limit) while assessing the defect variant")
        .contains("Peak memory: 1.96 GiB");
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
}
