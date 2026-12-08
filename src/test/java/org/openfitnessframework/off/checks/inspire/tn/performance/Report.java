package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * Turns the step files of a run into the job summary ({@code summary.md}) and the results file
 * ({@code results.json}) of PROJ-10 AC-15, and decides the run's verdict: it fails only on a
 * timeout or failed check, a memory kill (container or JVM) or wrong results; budgets only mark.
 *
 * <p>Step files in the output directory: {@code run.json} (written by {@code scripts/performance}:
 * commit, runner, kind, limits), and per variant {@code <variant>-generate.json}, {@code
 * <variant>-assess.json}, {@code <variant>-memory.json} (written inside the container) and {@code
 * <variant>-container.json} (the container's exit as Docker saw it).
 */
final class Report {

  /** The peak memory budget: 80 % of the 2 GiB limit (AC-14). */
  static final long MEMORY_BUDGET = 1_717_986_918L; // 1.6 GiB

  /** JVM exit code of -XX:+ExitOnOutOfMemoryError. */
  static final int JVM_OUT_OF_MEMORY_EXIT = 3;

  private Report() {}

  /**
   * Writes {@code results.json} and {@code summary.md} into the output directory.
   *
   * @param out the output directory with the step files
   * @return whether the run passed
   * @throws IOException if a file cannot be read or written
   */
  static boolean write(Path out) throws IOException {
    JsonObject run = readOrEmpty(out.resolve("run.json"));
    boolean local = !JsonTree.optionalString(run, "/kind").orElse("local").equals("github");
    Map<String, Object> results = new LinkedHashMap<>();
    results.put("run", JsonTree.plain(run));
    List<Object> variants = new ArrayList<>();
    List<String> runProblems = new ArrayList<>();
    StringBuilder md = new StringBuilder();
    StringBuilder body = new StringBuilder();
    for (Variant variant : Variant.values()) {
      Map<String, Object> v = new LinkedHashMap<>();
      List<String> problems = variant(out, variant, v, body);
      v.put("problems", problems);
      v.put("verdict", problems.isEmpty() ? "passed" : "failed");
      variants.add(v);
      for (String p : problems) {
        runProblems.add(label(variant) + ": " + p);
      }
    }
    boolean passed = runProblems.isEmpty();
    results.put("variants", variants);
    results.put("problems", runProblems);
    results.put("verdict", passed ? "passed" : "failed");
    Files.writeString(out.resolve("results.json"), Json.write(results), StandardCharsets.UTF_8);

    md.append("## Performance at the design target: ")
        .append(passed ? "passed ✅" : "failed ❌")
        .append("\n\n");
    if (local) {
      md.append("> **Local run** on ")
          .append(JsonTree.optionalNumber(run, "/runner/cpus").map(String::valueOf).orElse("?"))
          .append(" CPUs and ")
          .append(gib(JsonTree.optionalNumber(run, "/runner/memoryBytes").orElse(-1L)))
          .append(" for Docker. Its timings are not the budget check: only a run on a")
          .append(" GitHub-hosted runner checks the budget.\n\n");
    }
    md.append("| | |\n|---|---|\n");
    md.append("| Commit | `")
        .append(JsonTree.optionalString(run, "/commit").orElse("unknown"))
        .append("`")
        .append(JsonTree.optionalString(run, "/ref").map(r -> " (" + r + ")").orElse(""))
        .append(" |\n");
    md.append("| Runner | ")
        .append(local ? "local machine" : "GitHub-hosted runner")
        .append(", ")
        .append(JsonTree.optionalNumber(run, "/runner/cpus").map(String::valueOf).orElse("?"))
        .append(" CPUs, ")
        .append(gib(JsonTree.optionalNumber(run, "/runner/memoryBytes").orElse(-1L)))
        .append(" memory")
        .append(JsonTree.optionalString(run, "/runner/os").map(o -> ", " + o).orElse(""))
        .append(" |\n");
    md.append("| Container limits | ")
        .append(JsonTree.optionalString(run, "/limits/cpus").orElse("2"))
        .append(" CPUs, ")
        .append(JsonTree.optionalString(run, "/limits/memory").orElse("2g"))
        .append(" memory in total (heap, metaspace, threads, buffers); JVM ")
        .append(JsonTree.optionalString(run, "/limits/jvm").orElse("-XX:MaxRAMPercentage=75"))
        .append(" |\n");
    md.append("| Dataset | ")
        .append(JsonTree.optionalString(run, "/size").orElse("?"))
        .append(", seed ")
        .append(JsonTree.optionalNumber(run, "/seed").map(String::valueOf).orElse("?"))
        .append(" |\n");
    md.append("| Budgets | each check ≤ 5 min (half the OFE's 10-minute check timeout);")
        .append(
            " peak memory ≤ 1.6 GiB (80 % of 2 GiB). Above: marked *over budget*, not failed |\n");
    md.append('\n').append(body);
    if (!runProblems.isEmpty()) {
      md.append("### Why the run failed\n\n");
      for (String p : runProblems) {
        md.append("- ").append(p).append('\n');
      }
      md.append('\n');
    }
    md.append("<sub>The run fails only on CHECK_TIMEOUT or CHECK_FAILED, a memory kill (container")
        .append(" or JVM) or wrong results. Per-check times are the engine's own figures; two")
        .append(" checks share two CPUs, so the assessment takes longer than any one check. Peak")
        .append(" memory is the container's memory without the page cache, sampled every 200 ms.")
        .append(" Details: docs/operations.md, section \"Performance job\".</sub>\n");
    Files.writeString(out.resolve("summary.md"), md, StandardCharsets.UTF_8);
    return passed;
  }

  private static String label(Variant v) {
    return v == Variant.VALID ? "valid dataset" : "defect variant";
  }

  private static List<String> variant(
      Path out, Variant variant, Map<String, Object> v, StringBuilder md) throws IOException {
    List<String> problems = new ArrayList<>();
    String id = variant.id();
    v.put("variant", id);
    md.append("### ").append(variant == Variant.VALID ? "Valid dataset" : "Defect variant");
    md.append("\n\n");
    Path genFile = out.resolve(id + "-generate.json");
    if (!Files.isRegularFile(genFile)) {
      problems.add("not generated");
      md.append("Not generated.\n\n");
      return problems;
    }
    JsonObject gen = JsonTree.read(genFile);
    v.put("dataset", JsonTree.plain(gen));
    md.append("| Files | Size | Objects | Digest check | Generation |\n|---|---|---|---|---|\n");
    md.append("| ")
        .append(JsonTree.optionalNumber(gen, "/files").orElse(0L))
        .append(" | ")
        .append(gb(JsonTree.optionalNumber(gen, "/bytes").orElse(0L)))
        .append(" | ")
        .append(
            String.format(
                Locale.ROOT, "%,d", JsonTree.optionalNumber(gen, "/objectTotal").orElse(0L)))
        .append(" (")
        .append(
            String.format(Locale.ROOT, "%,d", JsonTree.optionalNumber(gen, "/links").orElse(0L)))
        .append(" road links) | ")
        .append(
            JsonTree.optionalString(gen, "/digestCheck").orElse("").equals("passed")
                ? "✅ every file matches"
                : "❌ " + JsonTree.optionalString(gen, "/digestCheck").orElse("not run"))
        .append(" | ")
        .append(duration(seconds(gen, "/generationSeconds")))
        .append(" |\n\n");
    for (JsonValue p : JsonTree.array(gen, "/problems")) {
      problems.add(JsonTree.string(p, ""));
    }
    if (!problems.isEmpty()) {
      return problems;
    }
    JsonObject container = readOrEmpty(out.resolve(id + "-container.json"));
    Optional<Long> exit = JsonTree.optionalNumber(container, "/exitCode");
    boolean oomKilled = JsonTree.bool(container, "/oomKilled");
    v.put("container", JsonTree.plain(container));
    Path assessFile = out.resolve(id + "-assess.json");
    JsonObject memory = readOrEmpty(out.resolve(id + "-memory.json"));
    if (Files.isRegularFile(assessFile)) {
      JsonObject assess = JsonTree.read(assessFile);
      v.put("assessment", JsonTree.plain(assess));
      memory = JsonTree.at(assess, "/memory").orElse(memory) instanceof JsonObject m ? m : memory;
      md.append("Assessment: ")
          .append(duration(seconds(assess, "/wallSeconds")))
          .append(" wall time, parallelism ")
          .append(JsonTree.optionalNumber(assess, "/parallelism").orElse(0L))
          .append(", check timeout ")
          .append(duration(JsonTree.optionalNumber(assess, "/checkTimeoutSeconds").orElse(0L)))
          .append(", JVM saw ")
          .append(JsonTree.optionalNumber(assess, "/jvm/cpus").orElse(0L))
          .append(" CPUs and a ")
          .append(gib(JsonTree.optionalNumber(assess, "/jvm/maxHeapBytes").orElse(-1L)))
          .append(" heap.\n\n");
      md.append("| Check | Wall time | Budget | Result |\n|---|---|---|---|\n");
      for (JsonValue c : JsonTree.array(assess, "/checks")) {
        String budget = JsonTree.optionalString(c, "/budget").orElse("");
        md.append("| ")
            .append(JsonTree.optionalString(c, "/title").orElse(""))
            .append(" | ")
            .append(duration(seconds(c, "/durationSeconds")))
            .append(" | ")
            .append(mark(budget))
            .append(" | ")
            .append(JsonTree.optionalString(c, "/result").orElse(""));
        List<JsonValue> limitations = JsonTree.array(c, "/limitations");
        if (!limitations.isEmpty()) {
          md.append(" (");
          for (int i = 0; i < limitations.size(); i++) {
            md.append(i > 0 ? ", " : "").append(JsonTree.string(limitations.get(i), ""));
          }
          md.append(')');
        }
        md.append(" |\n");
      }
      md.append('\n');
      for (JsonValue p : JsonTree.array(assess, "/problems")) {
        problems.add(JsonTree.string(p, ""));
      }
      if (variant == Variant.DEFECTS) {
        md.append("| Check | Count | Planted | Reported | |\n|---|---|---:|---:|---|\n");
        for (JsonValue r : JsonTree.array(assess, "/counts")) {
          long reported = JsonTree.optionalNumber(r, "/reported").orElse(-1L);
          md.append("| ")
              .append(JsonTree.optionalString(r, "/statement").orElse(""))
              .append(" | ")
              .append(JsonTree.optionalString(r, "/label").orElse(""))
              .append(" | ")
              .append(
                  String.format(
                      Locale.ROOT, "%,d", JsonTree.optionalNumber(r, "/planted").orElse(0L)))
              .append(" | ")
              .append(reported < 0 ? "missing" : String.format(Locale.ROOT, "%,d", reported))
              .append(" | ")
              .append(JsonTree.bool(r, "/ok") ? "✅" : "❌")
              .append(" |\n");
        }
        md.append('\n');
      }
    }
    long peak = JsonTree.optionalNumber(memory, "/peakBytes").orElse(-1L);
    String memoryMark = peak < 0 ? "not measured" : peak > MEMORY_BUDGET ? "over budget" : "within";
    Map<String, Object> mem = new LinkedHashMap<>();
    mem.put("figures", JsonTree.plain(memory));
    mem.put("budgetBytes", MEMORY_BUDGET);
    mem.put("budget", memoryMark);
    v.put("memory", mem);
    md.append("Peak memory: ")
        .append(peak < 0 ? "not measured" : gib(peak))
        .append(" ")
        .append(mark(memoryMark))
        .append(" (with page cache: ")
        .append(gib(JsonTree.optionalNumber(memory, "/peakWithCacheBytes").orElse(-1L)))
        .append("; limit seen inside: ")
        .append(gib(JsonTree.optionalNumber(memory, "/memoryLimitBytes").orElse(-1L)))
        .append(", ")
        .append(JsonTree.optionalString(memory, "/cpuLimit").orElse("?"))
        .append(" CPUs)\n\n");
    if (oomKilled || exit.orElse(0L) == 137) {
      problems.add(
          "the container was killed for memory (2 GiB limit) while assessing the "
              + label(variant));
    } else if (!Files.isRegularFile(assessFile)) {
      if (exit.orElse(-1L) == JVM_OUT_OF_MEMORY_EXIT) {
        problems.add("the JVM ran out of memory while assessing the " + label(variant));
      } else {
        problems.add(
            "the assessment of the "
                + label(variant)
                + " ended without results (exit code "
                + exit.map(String::valueOf).orElse("unknown")
                + ")");
      }
    }
    return problems;
  }

  private static JsonObject readOrEmpty(Path file) throws IOException {
    return Files.isRegularFile(file) ? JsonTree.read(file) : new JsonObject(Map.of());
  }

  private static double seconds(JsonValue root, String pointer) {
    return JsonTree.decimal(root, pointer).map(BigDecimal::doubleValue).orElse(-1.0);
  }

  static String mark(String budget) {
    return switch (budget) {
      case "within" -> "✅ within";
      case "over budget" -> "⚠️ over budget";
      case "timed out" -> "❌ timed out";
      default -> budget;
    };
  }

  static String duration(double seconds) {
    if (seconds < 0) {
      return "–";
    }
    if (seconds < 60) {
      return String.format(Locale.ROOT, "%.1f s", seconds);
    }
    long s = Math.round(seconds);
    return String.format(Locale.ROOT, "%d min %d s", s / 60, s % 60);
  }

  static String gib(long bytes) {
    return bytes < 0 ? "–" : String.format(Locale.ROOT, "%.2f GiB", bytes / 1073741824.0);
  }

  static String gb(long bytes) {
    return String.format(Locale.ROOT, "%.2f GB", bytes / 1e9);
  }
}
