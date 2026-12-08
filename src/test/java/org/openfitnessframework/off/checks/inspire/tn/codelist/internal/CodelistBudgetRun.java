package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The child JVM of {@link CodelistBudgetTest}: measures a generated snapshot with five bindings to
 * the vendored TN snapshots and prints one line with the figures.
 */
public final class CodelistBudgetRun {

  private CodelistBudgetRun() {}

  /**
   * Measures the snapshot.
   *
   * @param args the snapshot directory, the output directory, then the listed files
   * @throws Exception on any failure (the test sees a non-zero exit)
   */
  public static void main(String[] args) throws Exception {
    Path root = Path.of(args[0]);
    Path output = Files.createDirectories(Path.of(args[1]));
    List<String> files = Arrays.asList(args).subList(2, args.length);
    Measure.Setup setup =
        Measure.setup()
            .bindTn(Measure.TN_RO, "formOfWay", "FormOfWayValue")
            .bindTn(Measure.TN_RO, "formOfRoadNode", "FormOfRoadNodeValue")
            .bindTn(Measure.TN_RO, "surfaceCategory", "RoadSurfaceCategoryValue")
            .bindTn(
                Measure.TN,
                "direction",
                "LinkDirectionValue",
                "\"featureTypes\": [" + Measure.name(Measure.TN, "TrafficFlowDirection") + "]")
            .bindTn(Measure.TN, "restriction", "AccessRestrictionValue");
    long start = System.nanoTime();
    Measure.Run run = Measure.run(root, files, setup.artifacts, setup.parameters(), null, output);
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
            "CODELIST_BUDGET status=%s value=%s files=%d countedValues=%s validValues=%s groups=%d"
                + " heapPoolPeaksSumMiB=%.1f maxHeapMiB=%.1f seconds=%.2f",
            run.status().specName(),
            run.value(),
            run.count("files"),
            run.detail("countedValues"),
            run.detail("validValues"),
            run.count("groups"),
            peak / 1048576.0,
            Runtime.getRuntime().maxMemory() / 1048576.0,
            nanos / 1e9));
  }
}
