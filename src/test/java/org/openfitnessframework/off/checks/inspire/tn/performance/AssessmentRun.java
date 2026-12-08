package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.checks.inspire.tn.performance.Expectations.Expected;
import org.openfitnessframework.off.checks.inspire.tn.performance.Expectations.Row;
import org.openfitnessframework.off.checks.inspire.tn.performance.StatementsFile.Named;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessed;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Assessment;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Snapshot;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Statement;
import org.openfitnessframework.off.engine.events.EventListener;
import org.openfitnessframework.off.engine.events.OfeEvent;
import org.openfitnessframework.off.engine.execution.ExecutionSettings;
import org.openfitnessframework.off.engine.registry.RegisteredCheck;

/**
 * One assessment of PROJ-10 (AC-3): the four statements in one assessment through the engine
 * harness with the packaged plug-in JAR, the OFE's default check timeout and parallelism, the
 * dataset used in place. Each check's wall time is the engine's own figure from its {@code
 * check.finished} event. The records are compared with the expectations of the recorded dataset.
 */
final class AssessmentRun {

  /** Each check's budget: half the OFE's default check timeout (AC-13). */
  static final Duration CHECK_BUDGET = ExecutionSettings.DEFAULT_TIMEOUT.dividedBy(2);

  private AssessmentRun() {}

  /**
   * One check's figures.
   *
   * @param name the statement name
   * @param title the statement title
   * @param checkId the engine's check id
   * @param durationMillis the engine's run time of the check, or -1 if it reported none
   * @param result the outcome or the status with its value
   * @param limitations the limitation codes
   * @param budget {@code within}, {@code over budget} or {@code timed out}
   */
  record CheckFigures(
      String name,
      String title,
      String checkId,
      long durationMillis,
      String result,
      List<String> limitations,
      String budget) {}

  /**
   * The result of one assessment.
   *
   * @param parallelism the engine's parallelism
   * @param timeout the engine's check timeout
   * @param harnessMillis loading the plug-in JAR into a registry
   * @param wallMillis the whole assessment, from order to verified report
   * @param checks per statement its figures
   * @param rows the compared counts
   * @param problems what is not as expected; empty if the assessment passed
   */
  record Result(
      int parallelism,
      Duration timeout,
      long harnessMillis,
      long wallMillis,
      List<CheckFigures> checks,
      List<Row> rows,
      List<String> problems) {

    boolean passed() {
      return problems.isEmpty();
    }

    Map<String, Object> tree() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("parallelism", parallelism);
      m.put("checkTimeoutSeconds", timeout.toSeconds());
      m.put("harnessSeconds", harnessMillis / 1000.0);
      m.put("wallSeconds", wallMillis / 1000.0);
      List<Object> list = new ArrayList<>();
      for (CheckFigures c : checks) {
        Map<String, Object> cm = new LinkedHashMap<>();
        cm.put("name", c.name());
        cm.put("title", c.title());
        cm.put("checkId", c.checkId());
        cm.put("durationSeconds", c.durationMillis() < 0 ? -1 : c.durationMillis() / 1000.0);
        cm.put("budget", c.budget());
        cm.put("result", c.result());
        cm.put("limitations", c.limitations());
        list.add(cm);
      }
      m.put("checks", list);
      List<Object> rowList = new ArrayList<>();
      for (Row r : rows) {
        Map<String, Object> rm = new LinkedHashMap<>();
        rm.put("statement", r.statement());
        rm.put("label", r.label());
        rm.put("pointer", r.pointer());
        rm.put("planted", r.planted());
        rm.put("reported", r.reported() == null ? -1 : r.reported());
        rm.put("ok", r.ok());
        rowList.add(rm);
      }
      m.put("counts", rowList);
      m.put("problems", problems);
      m.put("verdict", passed() ? "passed" : "failed");
      return m;
    }
  }

  /**
   * Runs the assessment and judges it.
   *
   * @param jar the packaged plug-in JAR
   * @param data the dataset directory, exactly the dataset's files
   * @param artifacts the artifact directory
   * @param statements the four statements
   * @param recorded the recorded dataset, for the expectations
   * @return the figures and the judgement
   */
  static Result run(
      Path jar, Path data, Path artifacts, StatementsFile statements, Recorded recorded) {
    ExecutionSettings defaults = ExecutionSettings.defaults();
    Map<String, Long> durations = new ConcurrentHashMap<>();
    EventListener listener =
        (event, values) -> {
          if (event == OfeEvent.CHECK_FINISHED
              && values.get("check") instanceof String check
              && values.get("durationMs") instanceof Number ms) {
            durations.put(check, ms.longValue());
          }
        };
    List<String> problems = new ArrayList<>();
    List<Row> rows = new ArrayList<>();
    List<CheckFigures> checks = new ArrayList<>();
    long harnessStart = System.nanoTime();
    long harnessMillis;
    long wallMillis = -1;
    OfeEvent.addListener(listener);
    try (EngineHarness harness = EngineHarness.forJar(jar)) {
      harnessMillis = (System.nanoTime() - harnessStart) / 1_000_000;
      List<Statement> list = statements.statements().stream().map(Named::statement).toList();
      Assessment assessment =
          Assessment.of(Snapshot.inPlace(data), list.toArray(Statement[]::new))
              .withArtifactDirectory(artifacts)
              .withCheckTimeout(defaults.timeout())
              .withParallelism(defaults.parallelism());
      long start = System.nanoTime();
      @Nullable Assessed assessed = null;
      try {
        assessed = harness.assess(assessment);
      } catch (RuntimeException | AssertionError e) {
        problems.add(
            "the assessment did not complete: "
                + e.getClass().getSimpleName()
                + ": "
                + e.getMessage());
      }
      wallMillis = (System.nanoTime() - start) / 1_000_000;
      List<Expected> expected = Expectations.of(recorded);
      for (int i = 0; i < statements.statements().size(); i++) {
        Named named = statements.statements().get(i);
        String checkId =
            harness
                .registry()
                .find(named.statement().definition())
                .map(RegisteredCheck::id)
                .orElse("?");
        RecordResult record =
            assessed == null || i >= assessed.records().size() ? null : assessed.record(i);
        if (assessed != null) {
          problems.addAll(Expectations.judge(expected.get(i), record, rows));
        }
        long ms = durations.getOrDefault(checkId, -1L);
        List<String> limitations = record == null ? List.of() : record.limitationCodes();
        String budget =
            limitations.contains("CHECK_TIMEOUT")
                ? "timed out"
                : ms > CHECK_BUDGET.toMillis() ? "over budget" : ms < 0 ? "not measured" : "within";
        checks.add(
            new CheckFigures(
                named.name(),
                named.title(),
                checkId,
                ms,
                record == null ? "no record" : Expectations.describe(record),
                limitations,
                budget));
      }
    } finally {
      OfeEvent.removeListener(listener);
    }
    return new Result(
        defaults.parallelism(),
        defaults.timeout(),
        harnessMillis,
        wallMillis,
        checks,
        rows,
        problems);
  }
}
