package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The child JVM of {@link SchemaBudgetTest}: validates a generated snapshot with the TN Road bundle
 * and prints one line with the figures.
 */
public final class SchemaBudgetRun {

  private SchemaBudgetRun() {}

  /**
   * Validates the snapshot.
   *
   * @param args the snapshot directory, the output directory, then the listed files
   * @throws Exception on any failure (the test sees a non-zero exit)
   */
  public static void main(String[] args) throws Exception {
    Path root = Path.of(args[0]);
    Path output = Files.createDirectories(Path.of(args[1]));
    List<String> files = Arrays.asList(args).subList(2, args.length);
    byte[] bundle = Runs.tnBundle();
    long start = System.nanoTime();
    Runs.Run run =
        Runs.run(root, files, bundle, Runs.parameters(bundle, Runs.TN_RO, Runs.WFS), null, output);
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
            "SCHEMA_BUDGET outcome=%s files=%d valid=%d errors=%d groups=%d"
                + " heapPoolPeaksSumMiB=%.1f maxHeapMiB=%.1f seconds=%.2f",
            run.test().outcome(),
            run.count("files"),
            run.count("valid"),
            run.count("errors"),
            run.count("groups"),
            peak / 1048576.0,
            Runtime.getRuntime().maxMemory() / 1048576.0,
            nanos / 1e9));
  }
}
