package org.openfitnessframework.off.checks.inspire.tn.performance;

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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;

/**
 * PROJ-14 AC-4: on PROJ-10's scaled valid dataset (100,000 road links), reference resolution and
 * link–node geometry with PROJ-10's statements each complete with {@code earl:passed} in a separate
 * JVM with at most 64 MiB of heap, and reference resolution with the worst-case statement of AC-2
 * in 96 MiB. These replace the 256 MiB runs of PROJ-4 AC-26, PROJ-7 AC-22 and PROJ-8 AC-19. The
 * figures go to {@code target/resolution-budget.txt} and the test output; no timing is asserted.
 */
class ResolutionBudgetTest {

  /** The worst-case statement of AC-2. */
  static final Path WORST_CASE =
      Path.of("src", "test", "resources", "performance", "worst-case-reference-statement.json");

  private static Path dir = Path.of("");
  private static final List<String> FIGURES = new ArrayList<>();

  @BeforeAll
  static void generate() throws Exception {
    dir = Files.createTempDirectory("resolution-budget");
    RoadDatasetGenerator.generate(
        dir.resolve("snapshot"),
        Size.SCALED,
        Datasets.load().seed(),
        Variant.VALID,
        Runtime.getRuntime().availableProcessors());
  }

  @AfterAll
  static void clean() throws IOException {
    PerformanceMain.clear(dir);
    Path target = Path.of("target");
    if (Files.isDirectory(target)) {
      Files.write(target.resolve("resolution-budget.txt"), FIGURES, StandardCharsets.UTF_8);
    }
  }

  @Test
  void referenceResolutionWithProj10sStatementFitsIn64MiB() throws Exception {
    String figures = run("reference", StatementsFile.SOURCE, "reference", 64);
    assertThat(figures).contains("checked=600000").contains("resolved=600000");
  }

  @Test
  void linkNodeGeometryWithProj10sStatementFitsIn64MiB() throws Exception {
    String figures = run("topology", StatementsFile.SOURCE, "topology", 64);
    assertThat(figures).contains("links=100000").contains("within=200000");
  }

  @Test
  void referenceResolutionWithTheWorstCaseStatementFitsIn96MiB() throws Exception {
    String figures = run("reference", WORST_CASE, "reference-worst-case", 96);
    assertThat(figures).contains("checked=600000").contains("resolved=600000");
  }

  private static String run(String kind, Path statements, String name, int mebibytes)
      throws Exception {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add("-Xmx" + mebibytes + "m");
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(ResolutionBudgetRun.class.getName());
    command.add(kind);
    command.add(statements.toString());
    command.add(name);
    command.add(dir.resolve("snapshot").toString());
    command.add(dir.resolve("out-" + name).toString());
    Path log = dir.resolve(name + ".log");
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
    Matcher m = Pattern.compile("RESOLUTION_BUDGET .*").matcher(output);
    assertThat(m.find()).as(output).isTrue();
    String figures = m.group() + " heapMiB=" + mebibytes;
    synchronized (FIGURES) {
      FIGURES.add(figures);
    }
    System.out.println(figures);
    assertThat(figures).contains("outcome=PASSED").contains("limitations=[]").contains("files=25");
    return figures;
  }
}
