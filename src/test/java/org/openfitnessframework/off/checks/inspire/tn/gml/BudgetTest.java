package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * AC-26: a generated TN Road dataset of 100,000 links (about 500,000 objects) is indexed in a
 * separate JVM with at most 256 MiB of heap. The figures go to {@code
 * target/gml-reading-budget.txt} and the test output; no timing is asserted.
 */
class BudgetTest {

  static final int LINKS = 100_000;

  @TempDir Path dir;

  @Test
  void indexesOneHundredThousandLinksIn256MiB() throws Exception {
    List<String> files = RoadDatasetGenerator.generate(dir, LINKS, 4);
    long bytes = 0;
    for (String f : files) {
      bytes += Files.size(dir.resolve(f));
    }
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add("-Xmx256m");
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(BudgetRun.class.getName());
    command.add(dir.toString());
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
    Matcher m = Pattern.compile("BUDGET .*").matcher(output);
    assertThat(m.find()).as(output).isTrue();
    String figures =
        m.group()
            + String.format(
                java.util.Locale.ROOT, " links=%d datasetMiB=%.1f", LINKS, bytes / 1048576.0);
    Matcher objects = Pattern.compile("objects=(\\d+)").matcher(figures);
    assertThat(objects.find()).isTrue();
    assertThat(Long.parseLong(objects.group(1))).isEqualTo(5L * LINKS + 1);
    assertThat(figures).contains("problems=0").contains("files=12");
    record(figures);
  }

  private static void record(String figures) throws IOException {
    Path target = Path.of("target");
    if (Files.isDirectory(target)) {
      Files.writeString(
          target.resolve("gml-reading-budget.txt"), figures + "\n", StandardCharsets.UTF_8);
    }
    System.out.println(figures);
  }
}
