package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * The runner settings in effect in the runner layout (PROJ-15 AC-2, AC-3), read from {@code docker
 * compose config --format json} of the project the run started from {@code deploy/compose.yml} and
 * its test override: never copied into the test, so the summary shows what really ran.
 *
 * @param image the image of the runner
 * @param cpus the runner's CPU limit, e.g. {@code 2}
 * @param memoryBytes the runner container's memory limit, or -1
 * @param runnerHeapBytes the runner process's {@code -Xmx} from {@code JAVA_OPTS}, or -1
 * @param workerMaxHeapBytes {@code OFE_CHECK_WORKER_MAX_HEAP}, or -1 (off-engine's default 1 GiB)
 * @param runnerParallelism the runner's {@code OFE_CHECK_PARALLELISM}, or {@code CPUs}
 * @param ofeParallelism the {@code ofe} service's {@code OFE_CHECK_PARALLELISM}, or {@code CPUs}
 */
record RunnerSettings(
    String image,
    String cpus,
    long memoryBytes,
    long runnerHeapBytes,
    long workerMaxHeapBytes,
    String runnerParallelism,
    String ofeParallelism) {

  private static final Pattern XMX = Pattern.compile("-Xmx(\\d+)([kKmMgG]?)");

  /**
   * Reads the settings of the {@code runner} and {@code ofe} services.
   *
   * @param config the output of {@code docker compose config --format json}
   * @return the settings
   */
  static RunnerSettings of(JsonObject config) {
    JsonValue runner = JsonTree.at(config, "/services/runner").orElse(new JsonObject(Map.of()));
    JsonValue ofe = JsonTree.at(config, "/services/ofe").orElse(new JsonObject(Map.of()));
    String javaOpts = text(runner, "/environment/JAVA_OPTS").orElse("");
    return new RunnerSettings(
        text(runner, "/image").orElse("?"),
        text(runner, "/cpus").orElse("none"),
        bytes(text(runner, "/mem_limit").orElse("")),
        heap(javaOpts),
        bytes(text(runner, "/environment/OFE_CHECK_WORKER_MAX_HEAP").orElse("")),
        text(runner, "/environment/OFE_CHECK_PARALLELISM").orElse("CPUs"),
        text(ofe, "/environment/OFE_CHECK_PARALLELISM").orElse("CPUs"));
  }

  /** A string or a number as text. */
  private static Optional<String> text(JsonValue root, String pointer) {
    JsonValue v = JsonTree.at(root, pointer).orElse(null);
    if (v instanceof JsonString s) {
      return Optional.of(s.value());
    }
    if (v instanceof JsonNumber n) {
      return Optional.of(n.bigDecimalValue().stripTrailingZeros().toPlainString());
    }
    return Optional.empty();
  }

  /** Bytes from Compose's normalised byte count or a size such as {@code 2g}. */
  static long bytes(String value) {
    Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*([kKmMgG]?)[bB]?").matcher(value.trim());
    if (!m.matches()) {
      return -1;
    }
    BigDecimal n = new BigDecimal(m.group(1));
    long unit =
        switch (m.group(2).toLowerCase(Locale.ROOT)) {
          case "k" -> 1L << 10;
          case "m" -> 1L << 20;
          case "g" -> 1L << 30;
          default -> 1L;
        };
    return n.multiply(BigDecimal.valueOf(unit)).longValue();
  }

  /** The last {@code -Xmx} of the JVM options, as the JVM takes it. */
  static long heap(String javaOpts) {
    Matcher m = XMX.matcher(javaOpts);
    long heap = -1;
    while (m.find()) {
      heap = bytes(m.group(1) + m.group(2));
    }
    return heap;
  }

  /**
   * The settings as a tree for the step file.
   *
   * @return the tree
   */
  Map<String, Object> tree() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("image", image);
    m.put("cpus", cpus);
    m.put("memoryBytes", memoryBytes);
    m.put("runnerHeapBytes", runnerHeapBytes);
    m.put("workerMaxHeapBytes", workerMaxHeapBytes);
    m.put("runnerParallelism", runnerParallelism);
    m.put("ofeParallelism", ofeParallelism);
    return m;
  }
}
