package org.openfitnessframework.off.checks.inspire.tn.reference.internal;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The child JVM of {@link ReferenceBudgetTest}: resolves the node and network references of a
 * generated snapshot with {@code fragmentScope} {@code snapshot} and prints one line with the
 * figures.
 */
public final class ReferenceBudgetRun {

  private ReferenceBudgetRun() {}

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
    String parameters =
        "{\"properties\": [" + Runs.nodeEntries() + "], \"fragmentScope\": \"snapshot\"}";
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
            "REFERENCE_BUDGET outcome=%s files=%d checked=%d resolved=%d unresolved=%d groups=%d"
                + " heapPoolPeaksSumMiB=%.1f maxHeapMiB=%.1f seconds=%.2f",
            run.outcome().name(),
            run.count("files"),
            run.count("checked"),
            run.count("resolved"),
            run.count("unresolved"),
            run.count("groups"),
            peak / 1048576.0,
            Runtime.getRuntime().maxMemory() / 1048576.0,
            nanos / 1e9));
  }
}
