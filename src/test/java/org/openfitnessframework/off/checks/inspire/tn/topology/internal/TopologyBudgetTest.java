package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator;

/**
 * AC-19: PROJ-4's generated dataset of 100,000 road links and their nodes, split over several files
 * with every reference written as {@code #id}, is checked with {@code fragmentScope} {@code
 * snapshot} in a separate JVM with at most 256 MiB of heap. The figures go to {@code
 * target/link-node-geometry-budget.txt} and the test output; no timing is asserted.
 */
class TopologyBudgetTest {

  static final int LINKS = 100_000;

  @TempDir Path dir;

  @Test
  void judgesOneHundredThousandLinksAcrossFilesIn256MiB() throws Exception {
    Path snapshot = Files.createDirectories(dir.resolve("snapshot"));
    List<String> files = RoadDatasetGenerator.generate(snapshot, LINKS, 4, false, true);
    long bytes = 0;
    for (String f : files) {
      bytes += Files.size(snapshot.resolve(f));
    }
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add("-Xmx256m");
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(TopologyBudgetRun.class.getName());
    command.add(snapshot.toString());
    command.add(dir.resolve("out").toString());
    command.addAll(files);
    Path log = dir.resolve("child.log");
    Process child =
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    boolean done = child.waitFor(10, TimeUnit.MINUTES);
    if (!done) {
      child.destroyForcibly();
    }
    String output = Files.readString(log, StandardCharsets.UTF_8);
    assertThat(done).as("child finished").isTrue();
    assertThat(child.exitValue()).as(output).isZero();
    assertThat(output).doesNotContain("OutOfMemoryError");
    Matcher m = Pattern.compile("TOPOLOGY_BUDGET .*").matcher(output);
    assertThat(m.find()).as(output).isTrue();
    String figures =
        m.group()
            + String.format(Locale.ROOT, " links=%d datasetMiB=%.1f", LINKS, bytes / 1048576.0);
    assertThat(figures)
        .contains("outcome=PASSED")
        .contains("files=12")
        .contains("linksJudged=100000")
        .contains("endsAssessed=200000")
        .contains("within=200000")
        .contains("notAssessable=0");
    Path target = Path.of("target");
    if (Files.isDirectory(target)) {
      Files.writeString(
          target.resolve("link-node-geometry-budget.txt"), figures + "\n", StandardCharsets.UTF_8);
    }
    System.out.println(figures);
  }
}
