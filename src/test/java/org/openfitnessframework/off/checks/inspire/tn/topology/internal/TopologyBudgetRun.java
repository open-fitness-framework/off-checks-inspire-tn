package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The child JVM of {@link TopologyBudgetTest}: judges the links of a generated snapshot with {@code
 * fragmentScope} {@code snapshot} and prints one line with the figures.
 */
public final class TopologyBudgetRun {

  private TopologyBudgetRun() {}

  /**
   * Runs the check.
   *
   * @param args the snapshot directory, the output directory, then the listed files
   * @throws Exception on any failure (the test sees a non-zero exit)
   */
  public static void main(String[] args) throws Exception {
    Path root = Path.of(args[0]);
    Path output = Files.createDirectories(Path.of(args[1]));
    List<String> files = Arrays.asList(args).subList(2, args.length);
    String parameters = Runs.parameters("0.5", "\"fragmentScope\": \"snapshot\"");
    long start = System.nanoTime();
    Runs.Run run = Runs.run(root, files, parameters, null, output);
    long nanos = System.nanoTime() - start;
    long peak = 0;
    for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
      if (pool.getType() == MemoryType.HEAP) {
        peak += pool.getPeakUsage().getUsed();
      }
    }
    System.out.println(
        String.format(
            Locale.ROOT,
            "TOPOLOGY_BUDGET outcome=%s files=%d linksJudged=%d endsAssessed=%d within=%d"
                + " notAssessable=%d heapPoolPeaksSumMiB=%.1f maxHeapMiB=%.1f seconds=%.2f",
            run.outcome().name(),
            run.total("files"),
            run.count("links"),
            run.count("endsAssessed"),
            run.count("within"),
            run.count("notAssessable"),
            peak / 1048576.0,
            Runtime.getRuntime().maxMemory() / 1048576.0,
            nanos / 1e9));
  }
}
