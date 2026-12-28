package org.openfitnessframework.off.checks.inspire.tn.performance;

import com.sun.management.GarbageCollectionNotificationInfo;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import javax.management.ListenerNotFoundException;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;

/**
 * The peak live heap of the harness JVM (PROJ-16 AC-1): the largest amount of heap still in use
 * right after a garbage collection that reclaimed old objects, over the whole measurement.
 *
 * <p>Every collector of the JVM announces each collection with the memory of each heap area before
 * and after it. A <em>full</em> collection (the collector's "major GC": G1's full collection,
 * Serial's or Parallel's old-generation collection) reclaims every unreachable object, old ones
 * included; the heap in use right after it is what the program keeps alive at that moment. G1 runs
 * full collections only when its concurrent cycles cannot keep up, and its other collections leave
 * an unknown share of garbage in the old generation, so the measurement requests a full collection
 * ({@link System#gc()}, from its own thread) when the heap could hold more live data than the peak
 * so far: when, after any other collection, the heap in use without the eden space is above the
 * peak by more than {@value #MARGIN_PERCENT} %. Requests are spaced so that their pauses take at
 * most about 1/{@value #SPACING_FACTOR} of the time: the next one comes no sooner than {@value
 * #SPACING_FACTOR} times the last requested collection's pause after it, and never sooner than the
 * minimum interval ({@value #DEFAULT_INTERVAL_MILLIS} ms in the performance job). The heap in use
 * without eden after a collection is never below the live data then, so a live heap above the peak
 * is measured at the next allowed request. The measurement adds no JVM option; its extra full
 * collections are counted in the figures and named in docs/operations.md section 13.
 *
 * <p>After each full collection the figures so far are written to a progress file, so that a JVM
 * that runs out of memory still leaves the peak measured until then (EC-4).
 */
final class LiveHeap implements AutoCloseable {

  /** The shortest time between two requested full collections in the performance job. */
  static final long DEFAULT_INTERVAL_MILLIS = 1000;

  /** The time after a requested full collection is at least this many times its pause. */
  static final int SPACING_FACTOR = 20;

  /** A full collection is requested when the heap may exceed the peak by more than this. */
  static final int MARGIN_PERCENT = 10;

  /** The method, as named in the figures and in docs/operations.md section 13. */
  static final String METHOD =
      "heap in use right after each full garbage collection; a full collection is requested"
          + " (System.gc()) when, after another collection, the heap in use without eden is more"
          + " than "
          + MARGIN_PERCENT
          + " % above the peak so far, spaced at least "
          + SPACING_FACTOR
          + " times the last one's pause and "
          + DEFAULT_INTERVAL_MILLIS
          + " ms apart; no JVM option";

  private static final String MAJOR = "end of major GC";

  private final @Nullable Path progress;
  private final long intervalNanos;
  private final List<NotificationEmitter> emitters = new ArrayList<>();
  private final NotificationListener listener = this::handle;
  private final AtomicLong peak = new AtomicLong(-1);
  private final AtomicLong full = new AtomicLong();
  private final AtomicLong lastFullStart = new AtomicLong(-1);
  private final AtomicLong requested = new AtomicLong();
  private final AtomicLong seen = new AtomicLong();
  private final AtomicLong requestedPauseMillis = new AtomicLong();
  private volatile long lastPauseNanos;
  private final Set<String> collectors = new TreeSet<>();
  private final Set<String> heapPools = heapPools();
  private final long maxHeap = Runtime.getRuntime().maxMemory();
  private final Object lock = new Object();
  private final Thread requester;
  private volatile boolean open = true;
  private boolean pending;
  private long lastRequest;

  private LiveHeap(@Nullable Path progress, Duration interval) {
    this.progress = progress;
    this.intervalNanos = interval.toNanos();
    this.lastRequest = System.nanoTime() - intervalNanos;
    this.requester = new Thread(this::requestLoop, "performance-live-heap");
    this.requester.setDaemon(true);
  }

  /**
   * Starts the measurement with the performance job's interval.
   *
   * @param progress the file the figures are written to after each full collection, or {@code null}
   * @return the running measurement
   */
  static LiveHeap start(@Nullable Path progress) {
    return start(progress, Duration.ofMillis(DEFAULT_INTERVAL_MILLIS));
  }

  /**
   * Starts the measurement.
   *
   * @param progress the file the figures are written to after each full collection, or {@code null}
   * @param interval the shortest time between two requested full collections (the spacing by their
   *     pauses comes on top)
   * @return the running measurement
   */
  static LiveHeap start(@Nullable Path progress, Duration interval) {
    LiveHeap live = new LiveHeap(progress, interval);
    for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
      if (gc instanceof NotificationEmitter emitter) {
        emitter.addNotificationListener(live.listener, null, null);
        live.emitters.add(emitter);
        synchronized (live.collectors) {
          live.collectors.add(gc.getName());
        }
      }
    }
    live.requester.start();
    return live;
  }

  private void handle(Notification notification, @Nullable Object handback) {
    if (!open
        || !notification
            .getType()
            .equals(GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION)
        || !(notification.getUserData() instanceof CompositeData data)) {
      return;
    }
    GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from(data);
    seen.incrementAndGet();
    long used = withoutEden(info.getGcInfo().getMemoryUsageAfterGc(), heapPools);
    if (MAJOR.equals(info.getGcAction())) {
      full.incrementAndGet();
      if ("System.gc()".equals(info.getGcCause())) {
        long pause = info.getGcInfo().getDuration();
        requestedPauseMillis.addAndGet(pause);
        lastPauseNanos = pause * 1_000_000L;
      }
      peak.accumulateAndGet(used, Math::max);
      // After the peak: whoever sees this collection's start also sees its peak
      lastFullStart.accumulateAndGet(info.getGcInfo().getStartTime(), Math::max);
      writeProgress();
    } else if (exceeds(used, peak.get())) {
      synchronized (lock) {
        long now = System.nanoTime();
        long spacing = Math.max(intervalNanos, SPACING_FACTOR * lastPauseNanos);
        if (!pending && now - lastRequest >= spacing) {
          pending = true;
          lastRequest = now;
          lock.notifyAll();
        }
      }
    }
  }

  /**
   * Whether the heap in use after a collection may hold more live data than the peak so far.
   *
   * @param used the heap in use without eden after a collection
   * @param peak the peak so far, or -1
   * @return whether a full collection is worth requesting
   */
  static boolean exceeds(long used, long peak) {
    return peak < 0 || used * 100 > peak * (100L + MARGIN_PERCENT);
  }

  /**
   * The heap in use without the eden space.
   *
   * @param usage the memory of each area
   * @param heap the names of the heap areas; all areas count if empty
   * @return bytes
   */
  static long withoutEden(Map<String, MemoryUsage> usage, Set<String> heap) {
    long sum = 0;
    for (Map.Entry<String, MemoryUsage> e : usage.entrySet()) {
      String pool = e.getKey();
      if ((heap.isEmpty() || heap.contains(pool))
          && !pool.toLowerCase(Locale.ROOT).contains("eden")) {
        sum += e.getValue().getUsed();
      }
    }
    return sum;
  }

  private static Set<String> heapPools() {
    Set<String> names = new TreeSet<>();
    for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
      if (pool.getType() == MemoryType.HEAP) {
        names.add(pool.getName());
      }
    }
    return names;
  }

  @SuppressWarnings("ExplicitGC") // the measurement's own full collections (class comment)
  private void requestLoop() {
    while (open) {
      synchronized (lock) {
        while (open && !pending) {
          try {
            lock.wait();
          } catch (InterruptedException e) {
            return;
          }
        }
        if (!open) {
          return;
        }
      }
      requested.incrementAndGet();
      System.gc();
      synchronized (lock) {
        pending = false;
        lastRequest = System.nanoTime();
      }
    }
  }

  /**
   * The peak live heap so far.
   *
   * @return bytes, or -1 if no full collection happened yet
   */
  long peak() {
    return peak.get();
  }

  /**
   * The full collections so far, requested or not.
   *
   * @return the count
   */
  long fullCollections() {
    return full.get();
  }

  /**
   * When the last measured full collection started. Collections are announced with a delay, so a
   * rising count alone does not tell whether a collection ran after a given moment.
   *
   * @return milliseconds since the JVM started, or -1 if no full collection was measured yet
   */
  long lastFullCollectionStartMillis() {
    return lastFullStart.get();
  }

  /**
   * The full collections the measurement requested so far.
   *
   * @return the count
   */
  long requestedCollections() {
    return requested.get();
  }

  /**
   * The pauses of the full collections the measurement requested, in total.
   *
   * @return milliseconds
   */
  long requestedPauseMillis() {
    return requestedPauseMillis.get();
  }

  /**
   * All collections so far.
   *
   * @return the count
   */
  long collections() {
    return seen.get();
  }

  /**
   * The names of the JVM's collectors.
   *
   * @return the names, sorted
   */
  List<String> collectors() {
    synchronized (collectors) {
      return List.copyOf(collectors);
    }
  }

  /**
   * The figures so far.
   *
   * @return peak, the collections, the collectors, the heap limit and the method; the reason when
   *     nothing was measured
   */
  Map<String, Object> figures() {
    Map<String, Object> m = new LinkedHashMap<>();
    long p = peak.get();
    m.put("peakBytes", p);
    m.put("fullCollections", full.get());
    m.put("requestedFullCollections", requested.get());
    m.put("collections", seen.get());
    m.put("collectors", collectors());
    m.put("maxHeapBytes", maxHeap);
    m.put("requestedPauseSeconds", requestedPauseMillis.get() / 1000.0);
    m.put("minimumIntervalSeconds", intervalNanos / 1e9);
    m.put("method", METHOD);
    if (p < 0) {
      m.put(
          "reason",
          seen.get() == 0
              ? "no garbage collection happened during the assessment"
              : "no full garbage collection happened during the assessment");
    }
    return m;
  }

  private void writeProgress() {
    if (progress == null) {
      return;
    }
    synchronized (progress) {
      try {
        Path tmp = progress.resolveSibling(progress.getFileName() + ".tmp");
        Files.writeString(tmp, Json.write(figures()), StandardCharsets.UTF_8);
        Files.move(
            tmp, progress, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (IOException e) {
        // Progress is best effort.
      }
    }
  }

  /** Stops listening and requesting, and writes the figures to the progress file. */
  @Override
  public void close() {
    open = false;
    synchronized (lock) {
      lock.notifyAll();
    }
    try {
      requester.join(5000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    for (NotificationEmitter emitter : emitters) {
      try {
        emitter.removeNotificationListener(listener);
      } catch (ListenerNotFoundException e) {
        // Already removed.
      }
    }
    writeProgress();
  }
}
