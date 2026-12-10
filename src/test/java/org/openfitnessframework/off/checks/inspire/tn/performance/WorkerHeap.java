package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The check worker's heap operators deploy with (PROJ-16 AC-4, EC-3): the {@code
 * OFE_CHECK_WORKER_MAX_HEAP} of the {@code runner} service in {@code deploy/compose.yml}, or
 * off-engine's default of 1 GiB if the file sets none. The file is read as text (the measuring
 * image has no YAML library): the {@code runner:} key directly below {@code services:}, and in its
 * block the one environment key, as a map entry or a list item.
 *
 * @param bytes the worker heap in bytes
 * @param source where it came from, for the summary
 */
record WorkerHeap(long bytes, String source) {

  /** off-engine's default {@code checkWorkerMaxHeap}. */
  static final long OFE_DEFAULT = 1L << 30;

  /** The live heap budget: this share of the worker heap. */
  static final int BUDGET_PERCENT = 80;

  private static final String KEY = "OFE_CHECK_WORKER_MAX_HEAP";
  private static final Pattern ENTRY =
      Pattern.compile(
          "^\\s*(?:-\\s*)?[\"']?"
              + KEY
              + "[\"']?\\s*[:=]\\s*[\"']?([^\"'\\s#]+)[\"']?\\s*(?:#.*)?$");
  private static final Pattern INDENT = Pattern.compile("^(\\s*)");

  /**
   * Reads the worker heap from a Compose file.
   *
   * @param compose the file, or {@code null} if none was given
   * @return the worker heap and its source
   * @throws IOException if the file exists but cannot be read
   */
  static WorkerHeap read(@Nullable Path compose) throws IOException {
    if (compose == null || !Files.isRegularFile(compose)) {
      return new WorkerHeap(
          OFE_DEFAULT, "off-engine's default 1 GiB (deploy/compose.yml was not available)");
    }
    return parse(Files.readAllLines(compose, StandardCharsets.UTF_8));
  }

  /**
   * The worker heap of the {@code runner} service in the lines of a Compose file.
   *
   * @param lines the file's lines
   * @return the worker heap and its source
   */
  static WorkerHeap parse(List<String> lines) {
    int services = -1;
    int runner = -1;
    for (String line : lines) {
      if (line.isBlank() || line.strip().startsWith("#")) {
        continue;
      }
      int indent = indent(line);
      String key = line.strip();
      if (runner >= 0) {
        if (indent <= runner) {
          break;
        }
        Matcher m = ENTRY.matcher(line);
        if (m.matches()) {
          long bytes = RunnerSettings.bytes(m.group(1));
          if (bytes > 0) {
            return new WorkerHeap(bytes, "OFE_CHECK_WORKER_MAX_HEAP of deploy/compose.yml");
          }
        }
        continue;
      }
      if (services >= 0 && indent <= services) {
        services = -1;
      }
      if (services < 0 && indent == 0 && key.equals("services:")) {
        services = indent;
      } else if (services >= 0 && key.equals("runner:") && indent > services) {
        runner = indent;
      }
    }
    return new WorkerHeap(
        OFE_DEFAULT, "off-engine's default 1 GiB (deploy/compose.yml sets no " + KEY + ")");
  }

  private static int indent(String line) {
    Matcher m = INDENT.matcher(line);
    return m.find() ? m.group(1).length() : 0;
  }

  /**
   * The live heap budget.
   *
   * @return {@value #BUDGET_PERCENT} % of the worker heap, in bytes
   */
  long budget() {
    return bytes * BUDGET_PERCENT / 100;
  }

  /**
   * The figures for the results file.
   *
   * @return worker heap, its source, the share and the budget
   */
  Map<String, Object> tree() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("workerMaxHeapBytes", bytes);
    m.put("workerMaxHeapSource", source);
    m.put("budgetPercent", BUDGET_PERCENT);
    m.put("budgetBytes", budget());
    return m;
  }
}
