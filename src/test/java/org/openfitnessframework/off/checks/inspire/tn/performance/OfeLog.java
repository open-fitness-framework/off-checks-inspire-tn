package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

/**
 * The figures of one job in the JSON log of {@code ofe serve} (off-engine PROJ-15's event
 * catalogue), for the runner layout of PROJ-15 (AC-3): the OFE version, the parallelism and check
 * timeout in effect, the download (first {@code download.started} to last {@code
 * download.finished}), each check worker's start time ({@code runner.worker_started}, which the OFE
 * logs from the runner's result), each statement's run time ({@code check.finished}, the runner's
 * figure) and the job's end ({@code job.finished}). Lines of other jobs and lines that are not JSON
 * are skipped. The OFE never logs record contents or evidence, so nothing of the data is read here.
 */
final class OfeLog {

  /**
   * A check worker's start.
   *
   * @param source {@code built-in} or {@code plug-in <file>}
   * @param millis from the process start until connected and loaded
   */
  record WorkerStart(String source, long millis) {}

  private @Nullable String version;
  private @Nullable Long parallelism;
  private @Nullable Long timeoutSeconds;
  private @Nullable Instant firstDownload;
  private @Nullable Instant lastDownload;
  private int downloads;
  private long downloadBytes;
  private final List<String> downloadFailures = new ArrayList<>();
  private final List<WorkerStart> workers = new ArrayList<>();
  private final Map<String, Long> checkMillis = new LinkedHashMap<>();
  private final Map<String, String> checkProblems = new LinkedHashMap<>();
  private @Nullable String jobStatus;
  private @Nullable String jobCode;
  private @Nullable Long jobMillis;
  private int lines;

  private OfeLog() {}

  /**
   * Reads a log file.
   *
   * @param file the log of the {@code ofe} service ({@code docker compose logs --no-log-prefix})
   * @param jobId the job whose lines count, or {@code null} for every job
   * @return the figures; empty if the file does not exist
   * @throws IOException if the file cannot be read
   */
  static OfeLog read(Path file, @Nullable String jobId) throws IOException {
    OfeLog log = new OfeLog();
    if (Files.isRegularFile(file)) {
      for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        log.line(line, jobId);
      }
    }
    return log;
  }

  /**
   * Reads log lines.
   *
   * @param text the lines
   * @param jobId the job whose lines count, or {@code null} for every job
   * @return the figures
   */
  static OfeLog parse(String text, @Nullable String jobId) {
    OfeLog log = new OfeLog();
    text.lines().forEach(l -> log.line(l, jobId));
    return log;
  }

  private void line(String line, @Nullable String jobId) {
    int start = line.indexOf('{');
    if (start < 0) {
      return;
    }
    var parsed = OffJson.parse(line.substring(start).getBytes(StandardCharsets.UTF_8));
    if (!parsed.isValid() || !(parsed.value() instanceof JsonObject o)) {
      return;
    }
    Optional<String> event = JsonTree.optionalString(o, "/event");
    if (event.isEmpty()) {
      return;
    }
    Optional<String> job = JsonTree.optionalString(o, "/jobId");
    if (jobId != null && job.isPresent() && !job.get().equals(jobId)) {
      return;
    }
    lines++;
    switch (event.get()) {
      case "service.started" -> {
        if (JsonTree.optionalString(o, "/service").orElse("").equals("serve") || version == null) {
          version = JsonTree.optionalString(o, "/version").orElse(version);
        }
      }
      case "checks.loaded" -> {
        parallelism = JsonTree.optionalNumber(o, "/parallelism").orElse(parallelism);
        timeoutSeconds = JsonTree.optionalNumber(o, "/timeoutSeconds").orElse(timeoutSeconds);
      }
      case "download.started" -> {
        Instant ts = ts(o);
        if (ts != null && (firstDownload == null || ts.isBefore(firstDownload))) {
          firstDownload = ts;
        }
      }
      case "download.finished" -> {
        downloads++;
        downloadBytes += JsonTree.optionalNumber(o, "/bytes").orElse(0L);
        Instant ts = ts(o);
        if (ts != null && (lastDownload == null || ts.isAfter(lastDownload))) {
          lastDownload = ts;
        }
      }
      case "download.failed" ->
          downloadFailures.add(
              JsonTree.optionalString(o, "/file").orElse("?")
                  + ": "
                  + JsonTree.optionalString(o, "/code").orElse("?"));
      case "runner.worker_started" ->
          workers.add(
              new WorkerStart(
                  JsonTree.optionalString(o, "/source").orElse("?"),
                  JsonTree.optionalNumber(o, "/durationMs").orElse(-1L)));
      case "check.finished" -> {
        String statement = statement(o);
        JsonTree.optionalNumber(o, "/durationMs").ifPresent(ms -> checkMillis.put(statement, ms));
      }
      case "check.timeout" -> checkProblems.put(statement(o), "CHECK_TIMEOUT");
      case "check.failed" -> checkProblems.put(statement(o), "CHECK_FAILED");
      case "job.finished" -> {
        jobStatus = JsonTree.optionalString(o, "/status").orElse(null);
        jobCode = JsonTree.optionalString(o, "/code").orElse(null);
        jobMillis = JsonTree.optionalNumber(o, "/durationMs").orElse(null);
      }
      default -> {
        // not a figure of the runner layout
      }
    }
  }

  /** The statement: OFE 0.2.0 logs its index in the order (0, 1, …); an id is taken as well. */
  private static String statement(JsonValue o) {
    return JsonTree.optionalNumber(o, "/statement")
        .map(String::valueOf)
        .or(() -> JsonTree.optionalString(o, "/statement"))
        .orElse("?");
  }

  private static @Nullable Instant ts(JsonValue o) {
    try {
      return JsonTree.optionalString(o, "/ts").map(Instant::parse).orElse(null);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /**
   * The OFE version of {@code service.started}.
   *
   * @return the version, if logged
   */
  Optional<String> version() {
    return Optional.ofNullable(version);
  }

  /**
   * The download time: first start to last finish.
   *
   * @return seconds, or -1 if no download finished
   */
  double downloadSeconds() {
    if (firstDownload == null || lastDownload == null) {
      return -1;
    }
    return (lastDownload.toEpochMilli() - firstDownload.toEpochMilli()) / 1000.0;
  }

  /**
   * The run time of a statement as the runner reported it.
   *
   * @param index the statement's index in the order (OFE 0.2.0 logs it)
   * @param id the statement's id (logged by an OFE that names statements by id)
   * @return milliseconds, or -1 if not logged
   */
  long checkMillis(int index, String id) {
    return checkMillis.getOrDefault(Integer.toString(index), checkMillis.getOrDefault(id, -1L));
  }

  /**
   * The check workers' starts of the job.
   *
   * @return in log order
   */
  List<WorkerStart> workers() {
    return List.copyOf(workers);
  }

  /**
   * The job's status in {@code job.finished}.
   *
   * @return the status, if logged
   */
  Optional<String> jobStatus() {
    return Optional.ofNullable(jobStatus);
  }

  /**
   * The job's problem code in {@code job.finished}.
   *
   * @return the code, if logged
   */
  Optional<String> jobCode() {
    return Optional.ofNullable(jobCode);
  }

  /**
   * The figures as a tree for the step file.
   *
   * @return the tree
   */
  Map<String, Object> tree() {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("lines", lines);
    m.put("ofeVersion", version == null ? "unknown" : version);
    m.put("ofeParallelism", parallelism == null ? -1 : parallelism);
    m.put("ofeCheckTimeoutSeconds", timeoutSeconds == null ? -1 : timeoutSeconds);
    Map<String, Object> d = new LinkedHashMap<>();
    d.put("files", downloads);
    d.put("bytes", downloadBytes);
    d.put("seconds", downloadSeconds());
    d.put("failures", List.copyOf(downloadFailures));
    m.put("download", d);
    List<Object> w = new ArrayList<>();
    for (WorkerStart s : workers) {
      Map<String, Object> wm = new LinkedHashMap<>();
      wm.put("source", s.source());
      wm.put("seconds", s.millis() < 0 ? -1 : s.millis() / 1000.0);
      w.add(wm);
    }
    m.put("workerStarts", w);
    m.put("checkProblems", new LinkedHashMap<>(checkProblems));
    Map<String, Object> j = new LinkedHashMap<>();
    j.put("status", jobStatus == null ? "not logged" : jobStatus);
    j.put("code", jobCode == null ? "none" : jobCode);
    j.put("seconds", jobMillis == null ? -1 : jobMillis / 1000.0);
    m.put("jobFinished", j);
    return m;
  }
}
