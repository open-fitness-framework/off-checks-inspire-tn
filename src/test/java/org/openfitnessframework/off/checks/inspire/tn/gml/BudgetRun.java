package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.xml.namespace.QName;

/**
 * The child JVM of {@link BudgetTest}: reads a generated snapshot into the index and prints one
 * line with the figures.
 */
public final class BudgetRun {

  private BudgetRun() {}

  /**
   * Reads the snapshot.
   *
   * @param args the snapshot directory, then the listed files
   * @throws Exception on any failure (the test sees a non-zero exit)
   */
  public static void main(String[] args) throws Exception {
    Path root = Path.of(args[0]);
    List<String> files = Arrays.asList(args).subList(1, args.length);
    String base = "http://inspire.ec.europa.eu/schemas/base/3.3";
    IdentifierRule inspireId =
        IdentifierRule.of(
            new QName("http://inspire.ec.europa.eu/schemas/net/4.0", "inspireId"),
            List.of(new QName(base, "namespace"), new QName(base, "localId")),
            "{namespace}/{localId}");
    long start = System.nanoTime();
    GmlSnapshot result =
        GmlReader.withRules(List.of(inspireId)).read(SnapshotFiles.of(root, files));
    long nanos = System.nanoTime() - start;
    try {
      report(result, nanos);
    } finally {
      java.lang.ref.Reference.reachabilityFence(result);
    }
  }

  private static void report(GmlSnapshot result, long nanos) {
    System.gc();
    long retained = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    long peak = 0;
    for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
      if (pool.getType() == MemoryType.HEAP) {
        peak += pool.getPeakUsage().getUsed();
      }
    }
    long max = Runtime.getRuntime().maxMemory();
    System.out.println(
        String.format(
            Locale.ROOT,
            "BUDGET files=%d objects=%d identifiers=%d references=%d voidProperties=%d problems=%d"
                + " retainedHeapMiB=%.1f heapPoolPeaksSumMiB=%.1f maxHeapMiB=%.1f seconds=%.2f",
            result.files().size(),
            result.objects().size(),
            result.identifiers().size(),
            result.references().size(),
            result.voidProperties().size(),
            result.problems().size(),
            retained / 1048576.0,
            peak / 1048576.0,
            max / 1048576.0,
            nanos / 1e9));
  }
}
