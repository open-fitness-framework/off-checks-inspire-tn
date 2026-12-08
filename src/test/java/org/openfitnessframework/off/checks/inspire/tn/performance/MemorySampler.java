package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;

/**
 * Samples the memory of the container the JVM runs in (PROJ-10 AC-14), from its cgroup: every 200
 * ms the cgroup's memory without its page cache ({@code memory.current} minus {@code file} of
 * {@code memory.stat}, what {@code docker stats} shows), and its memory including the cache. The
 * page cache is left out of the budget figure because the kernel counts the 5 GB being read in the
 * cgroup but reclaims it at will. The peaks so far are written to a file every two seconds, so that
 * a container killed for memory still leaves its last figures. Supports cgroup v2 and v1; without a
 * cgroup (outside a container) nothing is sampled.
 *
 * <p>PROJ-15: the same sampler watches another container, the check runner of {@code
 * deploy/compose.yml}, through its cgroup directory in the host's cgroup tree (mounted read-only
 * into the helper container); it then also counts the cgroup's OOM kills, so a check worker killed
 * for memory is seen even when the runner process survives.
 */
final class MemorySampler {

  private static final Path V2 = Path.of("/sys/fs/cgroup");
  private static final java.util.regex.Pattern WHITESPACE = java.util.regex.Pattern.compile("\\s+");
  private static final Path V1 = Path.of("/sys/fs/cgroup/memory");

  private final @Nullable Path progress;
  private final Path dir;
  private final boolean v2;
  private final boolean available;
  private final Thread thread;
  private volatile boolean running = true;
  private volatile long peak = -1;
  private volatile long peakWithCache = -1;
  private final java.util.concurrent.atomic.AtomicLong samples =
      new java.util.concurrent.atomic.AtomicLong();

  private MemorySampler(@Nullable Path progress, @Nullable Path cgroup) {
    this.progress = progress;
    if (cgroup != null) {
      this.dir = cgroup;
      this.v2 = Files.isRegularFile(cgroup.resolve("memory.current"));
    } else {
      this.v2 = Files.isRegularFile(V2.resolve("memory.current"));
      this.dir = v2 ? V2 : V1;
    }
    this.available = v2 || Files.isRegularFile(dir.resolve("memory.usage_in_bytes"));
    this.thread = new Thread(this::loop, "performance-memory-sampler");
    this.thread.setDaemon(true);
  }

  /**
   * Starts sampling.
   *
   * @param progress the file the peaks so far are written to, or {@code null}
   * @return the running sampler
   */
  static MemorySampler start(@Nullable Path progress) {
    return begin(new MemorySampler(progress, null));
  }

  /**
   * Starts sampling another cgroup, e.g. the check runner container's (PROJ-15).
   *
   * @param progress the file the peaks so far are written to, or {@code null}
   * @param cgroup the cgroup directory (v2: with {@code memory.current}; v1: the memory
   *     controller's directory with {@code memory.usage_in_bytes})
   * @return the running sampler
   */
  static MemorySampler start(@Nullable Path progress, Path cgroup) {
    return begin(new MemorySampler(progress, cgroup));
  }

  /**
   * One reading of a cgroup's memory without its page cache, e.g. the runner idle before a job.
   *
   * @param cgroup the cgroup directory
   * @return bytes, or -1 if it cannot be read
   */
  static long current(Path cgroup) {
    MemorySampler s = new MemorySampler(null, cgroup);
    if (!s.available) {
      return -1;
    }
    s.sample();
    return s.peak;
  }

  private static MemorySampler begin(MemorySampler s) {
    if (s.available) {
      s.sample();
      s.thread.start();
    }
    return s;
  }

  private void loop() {
    long lastWrite = 0;
    while (running) {
      sample();
      long now = System.nanoTime();
      if (now - lastWrite > 2_000_000_000L) {
        writeProgress();
        lastWrite = now;
      }
      try {
        Thread.sleep(200);
      } catch (InterruptedException e) {
        return;
      }
    }
  }

  private void sample() {
    try {
      long current;
      long cache;
      if (v2) {
        current = readLong(dir.resolve("memory.current"));
        cache = stat(dir.resolve("memory.stat"), "file").orElse(0L);
      } else {
        current = readLong(dir.resolve("memory.usage_in_bytes"));
        cache =
            stat(dir.resolve("memory.stat"), "total_cache")
                .or(() -> stat(dir.resolve("memory.stat"), "cache"))
                .orElse(0L);
      }
      long without = Math.max(0, current - cache);
      if (without > peak) {
        peak = without;
      }
      if (current > peakWithCache) {
        peakWithCache = current;
      }
      samples.incrementAndGet();
    } catch (IOException | RuntimeException e) {
      // A failed sample is skipped; the figures say how many samples were taken.
    }
  }

  private void writeProgress() {
    if (progress == null) {
      return;
    }
    try {
      Path tmp = progress.resolveSibling(progress.getFileName() + ".tmp");
      Files.writeString(tmp, Json.write(figures()), StandardCharsets.UTF_8);
      Files.move(
          tmp, progress, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      // Progress is best effort.
    }
  }

  /**
   * The figures so far.
   *
   * @return source, samples, peaks, the kernel's own peak and the limits seen inside
   */
  Map<String, Object> figures() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("source", available ? (v2 ? "cgroup v2" : "cgroup v1") : "none");
    m.put("samples", samples.get());
    m.put("intervalMillis", 200);
    m.put("peakBytes", peak);
    m.put("peakWithCacheBytes", peakWithCache);
    m.put("kernelPeakWithCacheBytes", kernelPeak().orElse(-1L));
    if (dir.equals(V2) || dir.equals(V1)) {
      m.put("memoryLimitBytes", memoryLimit().orElse(-1L));
      m.put("cpuLimit", cpuLimit().orElse("none"));
    } else {
      m.put("memoryLimitBytes", limit(dir).orElse(-1L));
      m.put("oomKills", oomKills().orElse(-1L));
    }
    return m;
  }

  /**
   * The cgroup's count of processes killed for memory since it was created.
   *
   * @return the count, if the cgroup reports it
   */
  Optional<Long> oomKills() {
    return v2
        ? stat(dir.resolve("memory.events"), "oom_kill")
        : stat(dir.resolve("memory.oom_control"), "oom_kill");
  }

  long peak() {
    return peak;
  }

  boolean available() {
    return available;
  }

  private Optional<Long> kernelPeak() {
    try {
      Path f = v2 ? dir.resolve("memory.peak") : dir.resolve("memory.max_usage_in_bytes");
      return Files.isRegularFile(f) ? Optional.of(readLong(f)) : Optional.empty();
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * The memory limit of the container, if one is set.
   *
   * @return bytes
   */
  static Optional<Long> memoryLimit() {
    return limit(Files.isRegularFile(V2.resolve("memory.max")) ? V2 : V1);
  }

  private static Optional<Long> limit(Path cgroup) {
    try {
      Path f =
          Files.isRegularFile(cgroup.resolve("memory.max"))
              ? cgroup.resolve("memory.max")
              : cgroup.resolve("memory.limit_in_bytes");
      if (!Files.isRegularFile(f)) {
        return Optional.empty();
      }
      String s = Files.readString(f, StandardCharsets.US_ASCII).trim();
      if (s.equals("max")) {
        return Optional.empty();
      }
      long v = Long.parseLong(s);
      return v >= Long.MAX_VALUE / 2 ? Optional.empty() : Optional.of(v);
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /**
   * The CPU limit of the container, if one is set.
   *
   * @return the number of CPUs as a decimal text, e.g. {@code 2}
   */
  static Optional<String> cpuLimit() {
    try {
      Path v2 = V2.resolve("cpu.max");
      long quota;
      long period;
      if (Files.isRegularFile(v2)) {
        String[] parts =
            WHITESPACE.split(Files.readString(v2, StandardCharsets.US_ASCII).trim(), -1);
        if (parts[0].equals("max")) {
          return Optional.empty();
        }
        quota = Long.parseLong(parts[0]);
        period = Long.parseLong(parts[1]);
      } else {
        Path q = Path.of("/sys/fs/cgroup/cpu/cpu.cfs_quota_us");
        Path p = Path.of("/sys/fs/cgroup/cpu/cpu.cfs_period_us");
        if (!Files.isRegularFile(q) || !Files.isRegularFile(p)) {
          return Optional.empty();
        }
        quota = readLong(q);
        period = readLong(p);
        if (quota <= 0) {
          return Optional.empty();
        }
      }
      return Optional.of(
          new java.math.BigDecimal(quota)
              .divide(new java.math.BigDecimal(period), 2, java.math.RoundingMode.HALF_UP)
              .stripTrailingZeros()
              .toPlainString());
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  private static long readLong(Path f) throws IOException {
    return Long.parseLong(Files.readString(f, StandardCharsets.US_ASCII).trim());
  }

  private static Optional<Long> stat(Path f, String key) {
    try {
      for (String line : Files.readAllLines(f, StandardCharsets.US_ASCII)) {
        int space = line.indexOf(' ');
        if (space > 0 && line.substring(0, space).equals(key)) {
          return Optional.of(Long.parseLong(line.substring(space + 1).trim()));
        }
      }
    } catch (IOException | RuntimeException e) {
      return Optional.empty();
    }
    return Optional.empty();
  }

  /** Stops sampling, takes a last sample and writes the progress file. */
  void stop() {
    running = false;
    thread.interrupt();
    try {
      thread.join(2000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (available) {
      sample();
      writeProgress();
    }
  }
}
