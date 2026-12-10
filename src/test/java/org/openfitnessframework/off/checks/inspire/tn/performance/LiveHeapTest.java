package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.management.MemoryUsage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;
import org.openfitnessframework.off.core.json.JsonObject;

/** PROJ-16 AC-1, AC-2, EC-1: the harness's live heap measurement. */
class LiveHeapTest {

  /** The amount the statement keeps alive (AC-2: at least 256 MiB). */
  static final int KEEP_MIB = 256;

  /**
   * AC-2: in a JVM with the in-process layout's heap (1.5 GiB) and its default collector, a
   * statement keeps 256 MiB alive while it allocates and drops several times that amount; the peak
   * live heap is at least the amount kept alive and at most 25 % above it, while the committed heap
   * is above both.
   */
  @Test
  void thePeakLiveHeapFollowsTheDataKeptAliveNotTheCommittedHeap(@TempDir Path dir)
      throws Exception {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add("-Xmx1536m");
    command.add("-cp");
    command.add(System.getProperty("java.class.path"));
    command.add(LiveHeapProbe.class.getName());
    command.add(String.valueOf(KEEP_MIB));
    command.add("1");
    Path log = dir.resolve("probe.log");
    Process child =
        new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    boolean done = child.waitFor(3, TimeUnit.MINUTES);
    if (!done) {
      child.destroyForcibly();
    }
    String output = Files.readString(log, StandardCharsets.UTF_8);
    assertThat(done).as("child finished").isTrue();
    assertThat(child.exitValue()).as(output).isZero();
    Matcher m = Pattern.compile("LIVE_HEAP .*").matcher(output);
    assertThat(m.find()).as(output).isTrue();
    String line = m.group();
    System.out.println(line);
    long kept = figure(line, "kept");
    long peak = figure(line, "peak");
    long committed = figure(line, "committed");
    long allocated = figure(line, "allocated");
    assertThat(kept).as(line).isGreaterThanOrEqualTo(256L << 20);
    assertThat(allocated)
        .as("allocated and dropped several times the kept amount: " + line)
        .isGreaterThanOrEqualTo(LiveHeapProbe.MIN_FACTOR * kept);
    assertThat(figure(line, "full")).as(line).isPositive();
    assertThat(peak).as("at least the amount kept alive: " + line).isGreaterThanOrEqualTo(kept);
    assertThat(peak).as("at most 25 % above it: " + line).isLessThanOrEqualTo(kept * 5 / 4);
    assertThat(committed)
        .as("the committed heap above both: " + line)
        .isGreaterThan(peak)
        .isGreaterThan(kept);
  }

  private static long figure(String line, String name) {
    Matcher m = Pattern.compile("\\b" + name + "=(-?\\d+)").matcher(line);
    assertThat(m.find()).as(name + " in " + line).isTrue();
    return Long.parseLong(m.group(1));
  }

  /** The heap without eden: survivor and old areas count, eden and non-heap areas do not. */
  @Test
  void theHeapWithoutEdenLeavesOutEdenAndNonHeapAreas() {
    Map<String, MemoryUsage> usage = new LinkedHashMap<>();
    usage.put("G1 Eden Space", new MemoryUsage(0, 300, 400, -1));
    usage.put("G1 Survivor Space", new MemoryUsage(0, 20, 40, -1));
    usage.put("G1 Old Gen", new MemoryUsage(0, 500, 900, 1000));
    usage.put("Metaspace", new MemoryUsage(0, 70, 80, -1));
    Set<String> heap = Set.of("G1 Eden Space", "G1 Survivor Space", "G1 Old Gen");
    assertThat(LiveHeap.withoutEden(usage, heap)).isEqualTo(520);
    assertThat(LiveHeap.withoutEden(usage, Set.of())).isEqualTo(590);
  }

  /** A full collection is requested at the start and when the heap may exceed the peak by 10 %. */
  @Test
  void aFullCollectionIsWorthRequestingOnlyAboveThePeakAndItsMargin() {
    assertThat(LiveHeap.exceeds(1, -1)).isTrue();
    assertThat(LiveHeap.exceeds(1100, 1000)).isFalse();
    assertThat(LiveHeap.exceeds(1101, 1000)).isTrue();
    assertThat(LiveHeap.exceeds(900, 1000)).isFalse();
  }

  /**
   * AC-1, EC-1: the figures name the method, the heap limit and the collections; without a full
   * collection the peak is "not measured" with the reason; the progress file holds the figures.
   */
  @Test
  void theFiguresNameTheMethodAndTheReasonWhenNothingWasMeasured(@TempDir Path dir)
      throws Exception {
    Path progress = dir.resolve("valid-live-heap.json");
    LiveHeap live = LiveHeap.start(progress, java.time.Duration.ofHours(1));
    live.close();
    Map<String, Object> f = live.figures();
    assertThat(f).containsKeys("peakBytes", "fullCollections", "collections", "maxHeapBytes");
    assertThat(f.get("maxHeapBytes")).isEqualTo(Runtime.getRuntime().maxMemory());
    assertThat((String) f.get("method"))
        .contains("full garbage collection")
        .contains("System.gc()");
    if (live.peak() < 0) {
      assertThat((String) f.get("reason")).startsWith("no ");
    }
    JsonObject written = JsonTree.read(progress);
    assertThat(JsonTree.optionalNumber(written, "/maxHeapBytes"))
        .contains(Runtime.getRuntime().maxMemory());
    assertThat(Json.write(f)).contains("\"method\"");
  }
}
