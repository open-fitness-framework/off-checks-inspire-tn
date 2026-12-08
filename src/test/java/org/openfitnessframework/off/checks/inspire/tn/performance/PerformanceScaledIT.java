package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;

/**
 * PROJ-10 AC-9: the scaled size (100,000 links, both variants) through the same run as the design
 * target: digest check, then the four statements in one assessment through the engine harness with
 * the packaged plug-in JAR, the OFE's default timeout and parallelism. The valid dataset gives
 * passed, passed, passed and 1; the defect variant gives exactly the planted counts. This proves
 * that the generator's data is valid against the TN Road bundle and every check. One variant is on
 * disk at a time. The figures go to {@code target/performance-scaled-<variant>.json}.
 */
class PerformanceScaledIT {

  @TempDir Path dir;

  @Test
  void theValidScaledDatasetPassesEveryCheck() throws Exception {
    run(Variant.VALID);
  }

  @Test
  void theDefectVariantReportsExactlyThePlantedCounts() throws Exception {
    run(Variant.DEFECTS);
  }

  private void run(Variant variant) throws Exception {
    Datasets datasets = Datasets.load();
    Recorded recorded = datasets.get(Size.SCALED, variant);
    Path data = dir.resolve("snapshot");
    RoadDatasetGenerator.generate(
        data, Size.SCALED, datasets.seed(), variant, Runtime.getRuntime().availableProcessors());
    assertThat(FileDigests.compare(data, recorded, 4)).as("digest check").isEmpty();
    Path artifacts = Path.of("artifacts");
    AssessmentRun.Result result =
        AssessmentRun.run(
            Path.of(Objects.requireNonNull(System.getProperty("plugin.jar"), "plugin.jar")),
            data,
            artifacts,
            StatementsFile.load(StatementsFile.SOURCE, artifacts),
            recorded);
    Path target = Path.of("target");
    if (Files.isDirectory(target)) {
      Files.writeString(
          target.resolve("performance-scaled-" + variant.id() + ".json"),
          Json.write(result.tree()),
          StandardCharsets.UTF_8);
    }
    assertThat(result.problems()).isEmpty();
    assertThat(result.rows()).isNotEmpty().allMatch(Expectations.Row::ok);
    assertThat(result.checks())
        .hasSize(4)
        .allSatisfy(c -> assertThat(c.durationMillis()).isNotNegative());
    PerformanceMain.clear(data);
  }
}
