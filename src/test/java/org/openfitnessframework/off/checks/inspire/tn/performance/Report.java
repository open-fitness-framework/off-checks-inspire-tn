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
import org.jspecify.annotations.Nullable;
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
 *
 * <p>PROJ-15 adds the runner layout per variant: {@code <variant>-runner.json} (written by {@link
 * RunnerLayoutRun} in the helper container) and {@code <variant>-runner-container.json} (the
 * script's view of the services: whether they started, Docker's {@code OOMKilled} and restart count
 * of the runner container). The summary shows it beside the in-process layout; a run passes only if
 * both layouts pass on both variants. {@code run.json}'s {@code runnerLayout} is {@code run} or the
 * reason it was skipped (Docker Desktop, AC-8).
 *
 * <p>PROJ-16 judges the in-process memory by the <em>peak live heap</em> ({@link LiveHeap}, in
 * {@code <variant>-assess.json}, or {@code <variant>-live-heap.json} if the JVM ended early) at 80
 * % of the {@code checkWorkerMaxHeap} of {@code deploy/compose.yml} ({@link WorkerHeap}); the
 * in-process container peak is shown without a mark, as it follows the JVM's 1.5 GiB heap limit.
 * The runner layout keeps its container budget.
 */
final class Report {

  /** The runner layout's container peak budget: 80 % of the 2 GiB limit (PROJ-15 AC-4). */
  static final long MEMORY_BUDGET = 1_717_986_918L; // 1.6 GiB

  /** The label of the live heap figure, the same in the summary and the release notes. */
  static final String LIVE_HEAP_LABEL = "Peak live heap (what the checks keep alive)";

  /** The label of the container peak, the same in the summary and the release notes. */
  static final String CONTAINER_PEAK_LABEL =
      "Container peak memory without page cache (includes the JVM's committed heap)";

  /** The runner column of the live heap: the worker JVM's options are fixed by the OFE. */
  static final String RUNNER_LIVE_HEAP = "not measurable (fixed worker JVM)";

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
    return write(out, WorkerHeap.read(null));
  }

  /**
   * Writes {@code results.json} and {@code summary.md} into the output directory.
   *
   * @param out the output directory with the step files
   * @param worker the worker heap of deploy/compose.yml, for the live heap budget
   * @return whether the run passed
   * @throws IOException if a file cannot be read or written
   */
  static boolean write(Path out, WorkerHeap worker) throws IOException {
    JsonObject run = readOrEmpty(out.resolve("run.json"));
    boolean local = !JsonTree.optionalString(run, "/kind").orElse("local").equals("github");
    String runnerLayout = JsonTree.optionalString(run, "/runnerLayout").orElse("run");
    boolean withRunner = runnerLayout.equals("run");
    String size = JsonTree.optionalString(run, "/size").orElse("?");
    boolean judged = size.equals("full");
    Map<String, Object> results = new LinkedHashMap<>();
    results.put("run", JsonTree.plain(run));
    List<Object> variants = new ArrayList<>();
    List<String> runProblems = new ArrayList<>();
    StringBuilder md = new StringBuilder();
    StringBuilder body = new StringBuilder();
    for (Variant variant : Variant.values()) {
      Map<String, Object> v = new LinkedHashMap<>();
      List<String> problems = variant(out, variant, v, body, worker, judged);
      boolean generated = !v.containsKey("generationFailed");
      v.remove("generationFailed");
      List<String> runnerProblems =
          withRunner && generated ? runner(out, variant, v, body, worker, judged) : List.of();
      List<String> all = new ArrayList<>();
      for (String p : problems) {
        String prefix = generated ? "in-process layout, " : "";
        all.add(prefix + label(variant) + ": " + p);
      }
      for (String p : runnerProblems) {
        all.add("runner layout, " + label(variant) + ": " + p);
      }
      v.put("problems", problems);
      v.put("verdict", problems.isEmpty() ? "passed" : "failed");
      v.put("verdictBothLayouts", all.isEmpty() ? "passed" : "failed");
      variants.add(v);
      runProblems.addAll(all);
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
    if (!withRunner) {
      md.append("> **Runner layout skipped:** ").append(runnerLayout).append("\n\n");
    }
    if (!size.equals("full")) {
      md.append("> **Size ")
          .append(size)
          .append(":** times and memory are not judged at this size, only the result rules;")
          .append(" the budgets are a check of the full size on a GitHub-hosted runner.\n\n");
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
    md.append("| Layouts | ")
        .append(
            withRunner
                ? "in-process (the engine harness in the container above) and runner layout"
                    + " (`ofe serve` and `ofe runner` of `deploy/compose.yml`, one job through the"
                    + " job API, data over HTTPS on loopback)"
                : "in-process only")
        .append(" |\n");
    ofeVersion(out)
        .ifPresent(ver -> md.append("| OFE (runner layout) | ").append(ver).append(" |\n"));
    md.append("| Dataset | ")
        .append(size)
        .append(", seed ")
        .append(seed(out, run).map(String::valueOf).orElse("?"))
        .append(" |\n");
    md.append("| Budgets | each check ≤ 5 min (half the OFE's 10-minute check timeout);")
        .append(" in-process: peak live heap ≤ ")
        .append(gib(worker.budget()))
        .append(" (80 % of `checkWorkerMaxHeap` ")
        .append(gib(worker.bytes()))
        .append(", ")
        .append(worker.source())
        .append("), the container peak is shown, not judged; runner layout: container peak")
        .append(" memory ≤ 1.6 GiB (80 % of 2 GiB). Above: marked *over budget*, not failed |\n");
    md.append('\n').append(body);
    if (!runProblems.isEmpty()) {
      md.append("### Why the run failed\n\n");
      for (String p : runProblems) {
        md.append("- ").append(p).append('\n');
      }
      md.append('\n');
    }
    md.append("<sub>The run fails only on CHECK_TIMEOUT or CHECK_FAILED, a memory kill (container")
        .append(" or JVM), a failed job (RUNNER_FAILED, a download problem) or wrong results, in")
        .append(" either layout. Per-check times are the engine's own figures; two")
        .append(" checks share two CPUs, so the assessment takes longer than any one check. The")
        .append(
            " peak live heap is the heap in use right after a full garbage collection, the most")
        .append(" the checks kept alive at once; the container peak is the container's memory")
        .append(" without the page cache, sampled every 200 ms, and in-process follows the JVM's")
        .append(" heap limit.")
        .append(" Details: docs/operations.md, section \"Performance job\".</sub>\n");
    Files.writeString(out.resolve("summary.md"), md, StandardCharsets.UTF_8);
    return passed;
  }

  private static String label(Variant v) {
    return v == Variant.VALID ? "valid dataset" : "defect variant";
  }

  private static List<String> variant(
      Path out,
      Variant variant,
      Map<String, Object> v,
      StringBuilder md,
      WorkerHeap worker,
      boolean judged)
      throws IOException {
    List<String> problems = new ArrayList<>();
    String id = variant.id();
    v.put("variant", id);
    md.append("### ").append(variant == Variant.VALID ? "Valid dataset" : "Defect variant");
    md.append("\n\n");
    Path genFile = out.resolve(id + "-generate.json");
    if (!Files.isRegularFile(genFile)) {
      problems.add("not generated");
      v.put("generationFailed", true);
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
      v.put("generationFailed", true);
      return problems;
    }
    md.append("#### In-process layout\n\n");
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
    JsonObject assess = readOrEmpty(assessFile);
    JsonObject live = liveHeap(out, id);
    long livePeak = JsonTree.optionalNumber(live, "/peakBytes").orElse(-1L);
    String liveMark = liveMark(livePeak, worker, judged);
    long heapLimit =
        JsonTree.optionalNumber(live, "/maxHeapBytes")
            .or(() -> JsonTree.optionalNumber(assess, "/jvm/maxHeapBytes"))
            .orElse(-1L);
    Map<String, Object> lh = new LinkedHashMap<>();
    lh.put("label", LIVE_HEAP_LABEL);
    lh.put("peakBytes", livePeak);
    lh.putAll(worker.tree());
    lh.put("budget", liveMark);
    lh.put("heapLimitBytes", heapLimit);
    lh.put("figures", JsonTree.plain(live));
    v.put("liveHeap", lh);
    md.append(LIVE_HEAP_LABEL)
        .append(": ")
        .append(liveHeapCell(live, liveMark))
        .append(" (budget ")
        .append(gib(worker.budget()))
        .append(": 80 % of `checkWorkerMaxHeap` ")
        .append(gib(worker.bytes()))
        .append("; JVM heap limit ")
        .append(gib(heapLimit))
        .append(collections(live))
        .append(")\n\n");
    long peak = JsonTree.optionalNumber(memory, "/peakBytes").orElse(-1L);
    Map<String, Object> mem = new LinkedHashMap<>();
    mem.put("label", CONTAINER_PEAK_LABEL);
    mem.put("figures", JsonTree.plain(memory));
    mem.put("budget", "not judged");
    v.put("memory", mem);
    md.append(CONTAINER_PEAK_LABEL)
        .append(": ")
        .append(peak < 0 ? "not measured" : gib(peak))
        .append(", shown, not judged (with page cache: ")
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

  /** The runner layout of one variant, beside the in-process layout (PROJ-15 AC-3, AC-4). */
  private static List<String> runner(
      Path out,
      Variant variant,
      Map<String, Object> v,
      StringBuilder md,
      WorkerHeap worker,
      boolean judged)
      throws IOException {
    List<String> problems = new ArrayList<>();
    String id = variant.id();
    md.append("#### Runner layout\n\n");
    JsonObject services = readOrEmpty(out.resolve(id + "-runner-container.json"));
    Path file = out.resolve(id + "-runner.json");
    Map<String, Object> r = new LinkedHashMap<>();
    r.put("services", JsonTree.plain(services));
    v.put("runnerLayout", r);
    JsonObject runner = readOrEmpty(file);
    JsonObject assess = readOrEmpty(out.resolve(id + "-assess.json"));
    if (Files.isRegularFile(file)) {
      r.put("figures", JsonTree.plain(runner));
    }
    JsonObject memory =
        JsonTree.at(runner, "/memory").orElse(null) instanceof JsonObject m
            ? m
            : readOrEmpty(out.resolve(id + "-runner-memory.json"));
    long peak = JsonTree.optionalNumber(memory, "/peakBytes").orElse(-1L);
    String memoryMark = peak < 0 ? "not measured" : peak > MEMORY_BUDGET ? "over budget" : "within";
    r.put("memoryBudget", memoryMark);

    md.append("| | In-process layout | Runner layout |\n|---|---|---|\n");
    md.append("| Settings | ")
        .append(JsonTree.optionalNumber(assess, "/jvm/cpus").map(c -> c + " CPUs").orElse("–"))
        .append(", JVM heap ")
        .append(gib(JsonTree.optionalNumber(assess, "/jvm/maxHeapBytes").orElse(-1L)))
        .append(", ")
        .append(JsonTree.optionalNumber(assess, "/parallelism").map(String::valueOf).orElse("?"))
        .append(" statements at once | ")
        .append(settings(runner))
        .append(" |\n");
    md.append("| Download | – | ").append(download(runner)).append(" |\n");
    md.append("| Check worker start | – | ").append(workers(runner)).append(" |\n");
    md.append("| Total | ")
        .append(duration(seconds(assess, "/wallSeconds")))
        .append(" (assessment) | ")
        .append(duration(seconds(runner, "/job/seconds")))
        .append(" (job, submission to issued report")
        .append(
            JsonTree.optionalString(runner, "/job/status")
                .map(st -> st.equals("succeeded") ? "" : "; job " + st)
                .orElse(""))
        .append(JsonTree.optionalString(runner, "/job/code").map(c -> " " + c).orElse(""))
        .append(") |\n");
    List<JsonValue> inChecks = JsonTree.array(assess, "/checks");
    List<JsonValue> runnerChecks = JsonTree.array(runner, "/checks");
    int n = Math.max(inChecks.size(), runnerChecks.size());
    for (int i = 0; i < n; i++) {
      @Nullable JsonValue a = i < inChecks.size() ? inChecks.get(i) : null;
      @Nullable JsonValue b = i < runnerChecks.size() ? runnerChecks.get(i) : null;
      JsonValue named = b != null ? b : java.util.Objects.requireNonNull(a);
      String title = JsonTree.optionalString(named, "/title").orElse("check " + (i + 1));
      md.append("| ").append(title).append(" | ").append(cell(a)).append(" | ").append(cell(b));
      md.append(" |\n");
    }
    md.append("| Memory before the job (runner idle) | – | ")
        .append(gib(JsonTree.optionalNumber(memory, "/idleBytes").orElse(-1L)))
        .append(" |\n");
    JsonObject inMemory =
        JsonTree.at(assess, "/memory").orElse(null) instanceof JsonObject m
            ? m
            : readOrEmpty(out.resolve(id + "-memory.json"));
    long inPeak = JsonTree.optionalNumber(inMemory, "/peakBytes").orElse(-1L);
    JsonObject live = liveHeap(out, id);
    long livePeak = JsonTree.optionalNumber(live, "/peakBytes").orElse(-1L);
    md.append("| ")
        .append(LIVE_HEAP_LABEL)
        .append(" | ")
        .append(liveHeapCell(live, liveMark(livePeak, worker, judged)))
        .append(" | ")
        .append(RUNNER_LIVE_HEAP)
        .append(" |\n");
    md.append("| ")
        .append(CONTAINER_PEAK_LABEL)
        .append(" | ")
        .append(inPeak < 0 ? "not measured" : gib(inPeak))
        .append(" | ")
        .append(peak < 0 ? "not measured" : gib(peak))
        .append(" ")
        .append(mark(peak < 0 ? "" : memoryMark))
        .append(" |\n");
    md.append("| Peak memory with page cache | ")
        .append(gib(JsonTree.optionalNumber(inMemory, "/peakWithCacheBytes").orElse(-1L)))
        .append(" | ")
        .append(gib(JsonTree.optionalNumber(memory, "/peakWithCacheBytes").orElse(-1L)))
        .append(" |\n\n");

    if (variant == Variant.DEFECTS) {
      List<JsonValue> rows = JsonTree.array(runner, "/counts");
      if (!rows.isEmpty()) {
        md.append("| Check | Count | Planted | Reported (runner layout) | |\n")
            .append("|---|---|---:|---:|---|\n");
        for (JsonValue row : rows) {
          long reported = JsonTree.optionalNumber(row, "/reported").orElse(-1L);
          md.append("| ")
              .append(JsonTree.optionalString(row, "/statement").orElse(""))
              .append(" | ")
              .append(JsonTree.optionalString(row, "/label").orElse(""))
              .append(" | ")
              .append(
                  String.format(
                      Locale.ROOT, "%,d", JsonTree.optionalNumber(row, "/planted").orElse(0L)))
              .append(" | ")
              .append(reported < 0 ? "missing" : String.format(Locale.ROOT, "%,d", reported))
              .append(" | ")
              .append(JsonTree.bool(row, "/ok") ? "✅" : "❌")
              .append(" |\n");
        }
        md.append('\n');
      }
    }

    if (!JsonTree.bool(services, "/started") && !services.members().isEmpty()) {
      problems.add("the services of deploy/compose.yml did not become healthy");
    }
    if (JsonTree.bool(services, "/oomKilled")) {
      problems.add("the runner container was killed for memory (2 GiB limit)");
    }
    long restarts = JsonTree.optionalNumber(services, "/restarts").orElse(0L);
    if (restarts > 0) {
      problems.add("the runner container restarted " + restarts + " times during the job");
    }
    if (Files.isRegularFile(file)) {
      for (JsonValue p : JsonTree.array(runner, "/problems")) {
        String text = JsonTree.string(p, "");
        if (!problems.contains(text)) {
          problems.add(text);
        }
      }
    } else if (problems.isEmpty()) {
      problems.add(
          "the runner layout ended without results (helper exit code "
              + JsonTree.optionalNumber(services, "/helperExitCode")
                  .map(String::valueOf)
                  .orElse("unknown")
              + ")");
    }
    r.put("problems", problems);
    r.put("verdict", problems.isEmpty() ? "passed" : "failed");
    return problems;
  }

  /** The live heap figures: from the assessment, or the progress file if the JVM ended early. */
  private static JsonObject liveHeap(Path out, String id) throws IOException {
    JsonObject assess = readOrEmpty(out.resolve(id + "-assess.json"));
    if (JsonTree.at(assess, "/liveHeap").orElse(null) instanceof JsonObject m) {
      return m;
    }
    return readOrEmpty(out.resolve(id + "-live-heap.json"));
  }

  /**
   * The live heap's mark (PROJ-16 AC-4, AC-8, EC-1).
   *
   * @param peak the peak live heap, or -1
   * @param worker the worker heap of deploy/compose.yml
   * @param judged whether the run's size is judged (full)
   * @return {@code not measured}, {@code not judged}, {@code over budget} or {@code within}
   */
  static String liveMark(long peak, WorkerHeap worker, boolean judged) {
    if (peak < 0) {
      return "not measured";
    }
    if (!judged) {
      return "not judged";
    }
    return peak > worker.budget() ? "over budget" : "within";
  }

  /** The live heap with its mark, or "not measured" with the reason (EC-1). */
  private static String liveHeapCell(JsonObject live, String mark) {
    long peak = JsonTree.optionalNumber(live, "/peakBytes").orElse(-1L);
    if (peak < 0) {
      return "not measured: "
          + JsonTree.optionalString(live, "/reason")
              .orElse("the assessment left no live heap figures");
    }
    return gib(peak) + " " + mark(mark);
  }

  private static String collections(JsonObject live) {
    Optional<Long> full = JsonTree.optionalNumber(live, "/fullCollections");
    if (full.isEmpty()) {
      return "";
    }
    return "; "
        + full.get()
        + " full collections, "
        + JsonTree.optionalNumber(live, "/requestedFullCollections").orElse(0L)
        + " requested by the measurement"
        + JsonTree.decimal(live, "/requestedPauseSeconds")
            .map(p -> ", " + duration(p.doubleValue()) + " of their pauses")
            .orElse("");
  }

  /** One check's cell: time, mark, result. */
  private static String cell(@Nullable JsonValue c) {
    if (c == null) {
      return "–";
    }
    StringBuilder b = new StringBuilder();
    b.append(duration(seconds(c, "/durationSeconds")))
        .append(" ")
        .append(mark(JsonTree.optionalString(c, "/budget").orElse("")))
        .append(" · ")
        .append(JsonTree.optionalString(c, "/result").orElse(""));
    List<JsonValue> limitations = JsonTree.array(c, "/limitations");
    if (!limitations.isEmpty()) {
      b.append(" (");
      for (int i = 0; i < limitations.size(); i++) {
        b.append(i > 0 ? ", " : "").append(JsonTree.string(limitations.get(i), ""));
      }
      b.append(')');
    }
    return b.toString();
  }

  private static String settings(JsonObject runner) {
    if (!(JsonTree.at(runner, "/settings").orElse(null) instanceof JsonObject s)) {
      return "not recorded";
    }
    return JsonTree.optionalString(s, "/cpus").orElse("?")
        + " CPUs, container "
        + gib(JsonTree.optionalNumber(s, "/memoryBytes").orElse(-1L))
        + ", runner heap "
        + gib(JsonTree.optionalNumber(s, "/runnerHeapBytes").orElse(-1L))
        + ", checkWorkerMaxHeap "
        + gib(JsonTree.optionalNumber(s, "/workerMaxHeapBytes").orElse(-1L))
        + ", "
        + JsonTree.optionalString(s, "/runnerParallelism").orElse("?")
        + " statements at once (ofe: "
        + JsonTree.optionalString(s, "/ofeParallelism").orElse("?")
        + ")";
  }

  private static String download(JsonObject runner) {
    double secs = seconds(runner, "/log/download/seconds");
    long files = JsonTree.optionalNumber(runner, "/log/download/files").orElse(0L);
    if (files == 0) {
      List<JsonValue> failures = JsonTree.array(runner, "/log/download/failures");
      return failures.isEmpty() ? "–" : "failed: " + JsonTree.string(failures.get(0), "");
    }
    return duration(secs)
        + ", "
        + files
        + " files, "
        + gb(JsonTree.optionalNumber(runner, "/log/download/bytes").orElse(0L));
  }

  private static String workers(JsonObject runner) {
    List<JsonValue> starts = JsonTree.array(runner, "/log/workerStarts");
    if (starts.isEmpty()) {
      return "–";
    }
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < starts.size(); i++) {
      b.append(i > 0 ? "; " : "")
          .append(duration(seconds(starts.get(i), "/seconds")))
          .append(" (")
          .append(JsonTree.optionalString(starts.get(i), "/source").orElse("?"))
          .append(')');
    }
    return b.toString();
  }

  private static Optional<String> ofeVersion(Path out) throws IOException {
    for (Variant variant : Variant.values()) {
      Optional<String> v =
          JsonTree.optionalString(
              readOrEmpty(out.resolve(variant.id() + "-runner.json")), "/log/ofeVersion");
      if (v.isPresent() && !v.get().equals("unknown")) {
        return v;
      }
    }
    return Optional.empty();
  }

  /** The dataset's seed: from the generation step files (AC-13), or from run.json. */
  private static Optional<Long> seed(Path out, JsonObject run) throws IOException {
    for (Variant variant : Variant.values()) {
      Optional<Long> seed =
          JsonTree.optionalNumber(
              readOrEmpty(out.resolve(variant.id() + "-generate.json")), "/seed");
      if (seed.isPresent()) {
        return seed;
      }
    }
    return JsonTree.optionalNumber(run, "/seed");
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
