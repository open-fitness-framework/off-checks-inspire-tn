package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.lang.management.ManagementFactory;
import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The child JVM of {@link LiveHeapTest} (PROJ-16 AC-2): runs the harness's live heap measurement
 * ({@link LiveHeap}, with the performance job's settings) around a statement that keeps a known
 * amount of data alive while it allocates and drops several times that amount, and prints one line
 * with the figures.
 *
 * <p>The statement first builds the kept data, then replaces kept objects in a fixed pseudo-random
 * order: each replaced object is dropped after it has aged, so the old generation fills with
 * garbage while the amount kept alive stays the same; beside that it allocates short-lived objects
 * that die young. It allocates at least {@value #MIN_FACTOR} times the kept amount, and goes on
 * (for at most {@value #MAX_SECONDS} s) until the measurement has seen a full collection that
 * started after the kept data was complete. One that ran shortly before and is announced only
 * afterwards does not count: it measured less than the kept amount.
 *
 * <p>Arguments: the amount kept alive in MiB; the short-lived MiB allocated per replaced MiB.
 */
public final class LiveHeapProbe {

  /** Each object kept or dropped: 16 KiB including its header, small enough for any region. */
  static final int OBJECT_BYTES = 16 * 1024 - 16;

  /** The statement allocates at least this many times the kept amount. */
  static final int MIN_FACTOR = 4;

  /** It goes on for at most this long until the measurement has seen a full collection. */
  static final long MAX_SECONDS = 60;

  private static volatile @Nullable Object sink;

  private LiveHeapProbe() {}

  /**
   * Runs the statement.
   *
   * @param args see the class comment
   */
  public static void main(String[] args) {
    int keepMiB = Integer.parseInt(args[0]);
    int shortLived = Integer.parseInt(args[1]);
    int perMiB = (1 << 20) / (OBJECT_BYTES + 16);
    long allocatedMiB = 0;
    List<byte[]> kept = new ArrayList<>();
    LiveHeap live = LiveHeap.start(null);
    long start = System.nanoTime();
    try {
      for (int i = 0; i < keepMiB * perMiB; i++) {
        kept.add(new byte[OBJECT_BYTES]);
      }
      long minimum = (long) MIN_FACTOR * keepMiB;
      long deadline = System.nanoTime() + MAX_SECONDS * 1_000_000_000L;
      long complete = ManagementFactory.getRuntimeMXBean().getUptime();
      long state = 20261210L;
      int n = kept.size();
      while (System.nanoTime() < deadline
          && (allocatedMiB < minimum || live.lastFullCollectionStartMillis() <= complete)) {
        for (int i = 0; i < perMiB; i++) {
          state = state * 6364136223846793005L + 1442695040888963407L;
          kept.set((int) ((state >>> 33) % n), new byte[OBJECT_BYTES]);
        }
        for (int i = 0; i < perMiB * shortLived; i++) {
          sink = new byte[OBJECT_BYTES];
        }
        allocatedMiB += 1 + shortLived;
      }
    } finally {
      live.close();
      Reference.reachabilityFence(kept);
    }
    if (sink == null) {
      throw new IllegalStateException("nothing allocated");
    }
    System.out.println(
        String.format(
            Locale.ROOT,
            "LIVE_HEAP kept=%d peak=%d committed=%d max=%d allocated=%d full=%d requested=%d"
                + " collections=%d seconds=%.1f collectors=%s",
            (long) kept.size() * (OBJECT_BYTES + 16),
            live.peak(),
            Runtime.getRuntime().totalMemory(),
            Runtime.getRuntime().maxMemory(),
            allocatedMiB << 20,
            live.fullCollections(),
            live.requestedCollections(),
            live.collections(),
            (System.nanoTime() - start) / 1e9,
            String.join("+", live.collectors()).replace(' ', '_')));
  }
}
