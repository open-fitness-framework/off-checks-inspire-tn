package org.openfitnessframework.off.checks.inspire.tn.performance;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.e2e.TestGateway;
import org.openfitnessframework.off.checks.inspire.tn.e2e.TestHttps;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.RecordedFile;
import org.openfitnessframework.off.checks.inspire.tn.performance.Expectations.Expected;
import org.openfitnessframework.off.checks.inspire.tn.performance.Expectations.Row;
import org.openfitnessframework.off.checks.inspire.tn.performance.StatementsFile.Named;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Evidence;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.canon.Jcs;
import org.openfitnessframework.off.core.jose.InMemoryKeyLookup;
import org.openfitnessframework.off.core.jose.P256PublicKey;
import org.openfitnessframework.off.core.jose.ReportVerifier;
import org.openfitnessframework.off.core.jose.VerifiedReport;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.AssertionRecord;
import org.openfitnessframework.off.core.model.EvidenceItem;
import org.openfitnessframework.off.core.model.FitnessReport;

/**
 * The runner layout of PROJ-15 (AC-1 to AC-4), the part that runs in the helper container on the
 * host network while {@code scripts/performance} starts {@code deploy/compose.yml}:
 *
 * <ol>
 *   <li>serves the test gateway's JWKS and the dataset over HTTPS (a CA generated now) on loopback,
 *       and writes {@code endpoints.env} for the script (port, JWKS URL);
 *   <li>waits for the script's {@code go.env} (the services started, the runner container's id),
 *       then for {@code /readyz} 200;
 *   <li>reads the runner container's memory idle, then samples it while one job with the four
 *       statements runs, the dataset named as a file list of https URLs (a manifest snapshot);
 *   <li>fetches the report and its evidence, judges the records with PROJ-10's expectations, and
 *       takes the download, worker start and check times from the OFE's log;
 *   <li>writes {@code <variant>-runner.json}; exit 0 if the layout passed on this variant.
 * </ol>
 *
 * The handshake files are in the work folder shared with the script. Nothing of the data, the keys
 * or the tokens is written to the results.
 */
final class RunnerLayoutRun {

  /** The issuer of the test override (scripts/performance-image/compose.runner-layout.yml). */
  static final String ISSUER = "https://ofe.test.example/issuer";

  /** Where {@code ofe serve} serves evidence: the path of the override's evidence base URL. */
  static final String EVIDENCE_PATH = "/evidence/";

  private static final String ORDER_FORMAT = "https://open-fitness-framework.org/ofe/order/v1";
  private static final String ASSET = "https://ofe.test.example/performance/road-network";
  private static final Duration START_LIMIT = Duration.ofMinutes(10);
  private static final Duration JOB_LIMIT = Duration.ofMinutes(60);
  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  private RunnerLayoutRun() {}

  /**
   * Runs the layout on one variant.
   *
   * @param recorded the dataset as recorded
   * @param data the dataset directory (read-only)
   * @param out the output folder
   * @param work the work folder shared with the script
   * @param statements the four statements
   * @param cgroups the host's cgroup tree, mounted read-only
   * @return whether the layout passed on this variant
   * @throws IOException if a file cannot be read or written
   * @throws InterruptedException if interrupted
   */
  static boolean run(
      Recorded recorded, Path data, Path out, Path work, StatementsFile statements, Path cgroups)
      throws IOException, InterruptedException {
    String variant = recorded.variant().id();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("size", recorded.size().id());
    m.put("variant", variant);
    List<String> problems = new ArrayList<>();
    Path tls = Files.createDirectories(work.resolve("tls"));
    try (TestGateway gateway = new TestGateway();
        TestHttps server = TestHttps.directory(tls, "/data", data)) {
      int port = freePort();
      writeAtomically(
          work.resolve("endpoints.env"),
          "OFE_PORT=" + port + "\nOFE_GATEWAY_JWKS_URL=" + gateway.jwksUrl() + "\n");
      System.out.printf("runner layout (%s): serving the dataset and the gateway%n", variant);

      Map<String, String> go = awaitGo(work.resolve("go.env"));
      settings(work, m);
      if (!"true".equals(go.get("STARTED"))) {
        problems.add(
            "the services of deploy/compose.yml did not become healthy (docker compose up --wait"
                + " failed; see the services' logs)");
        return finish(out, variant, m, problems);
      }
      Ofe ofe = new Ofe(port, gateway);
      if (!ofe.awaitReady(START_LIMIT)) {
        problems.add(
            "/readyz of ofe serve did not answer 200 within "
                + START_LIMIT.toMinutes()
                + " minutes");
        return finish(out, variant, m, problems);
      }
      Optional<Path> cgroup = cgroup(cgroups, go.getOrDefault("RUNNER_CONTAINER", ""));
      m.put("cgroup", cgroup.isPresent() ? "found" : "not found");
      Thread.sleep(2000);
      long idle = cgroup.map(MemorySampler::current).orElse(-1L);

      String order = order(recorded, statements, server);
      MemorySampler sampler =
          cgroup.isPresent()
              ? MemorySampler.start(out.resolve(variant + "-runner-memory.json"), cgroup.get())
              : MemorySampler.start(null, work.resolve("no-cgroup"));
      Instant submitted = Instant.now();
      long start = System.nanoTime();
      @Nullable JsonObject job = null;
      @Nullable String id = null;
      try {
        HttpResponse<String> response = ofe.send("POST", "/v1/jobs", order, true);
        if (response.statusCode() != 202) {
          problems.add(
              "the job was refused: HTTP "
                  + response.statusCode()
                  + " "
                  + JsonTree.optionalString(parse(response.body()), "/code").orElse(""));
        } else {
          id = JsonTree.string(parse(response.body()), "/id");
          job = ofe.await(id, JOB_LIMIT);
        }
      } finally {
        sampler.stop();
      }
      double clientSeconds = (System.nanoTime() - start) / 1e9;
      Map<String, Object> memory = new LinkedHashMap<>(sampler.figures());
      memory.put("idleBytes", idle);
      m.put("memory", memory);
      sampler
          .oomKills()
          .filter(n -> n > 0)
          .ifPresent(n ->
              problems.add(
                  "a process of the runner container was killed for memory ("
                      + n
                      + " OOM kills in its cgroup, 2 GiB limit)"));

      Map<String, Object> jm = new LinkedHashMap<>();
      jm.put("submittedAt", submitted.toString());
      jm.put("clientSeconds", round(clientSeconds));
      if (job == null && id != null) {
        problems.add("the job did not finish within " + JOB_LIMIT.toMinutes() + " minutes");
      }
      if (job != null) {
        String status = JsonTree.optionalString(job, "/status").orElse("?");
        jm.put("status", status);
        JsonTree.optionalString(job, "/code").ifPresent(c -> jm.put("code", c));
        jm.put("seconds", between(job, "/createdAt", "/finishedAt"));
        jm.put("queuedSeconds", between(job, "/createdAt", "/startedAt"));
        if (!status.equals("succeeded")) {
          problems.add(
              "the job ended "
                  + status
                  + JsonTree.optionalString(job, "/code").map(c -> " with " + c).orElse("")
                  + "; no check results to judge");
        }
      }
      m.put("job", jm);

      // The OFE's log of this job, streamed into the work folder by the script
      Thread.sleep(3000);
      OfeLog log = OfeLog.read(work.resolve("ofe.log"), id);
      m.put("log", log.tree());
      List<Expected> expected = Expectations.of(recorded);
      List<Row> rows = new ArrayList<>();
      List<RecordResult> records = List.of();
      if (id != null
          && job != null
          && "succeeded".equals(JsonTree.optionalString(job, "/status").orElse(""))) {
        try {
          records = ofe.records(id);
        } catch (RuntimeException | AssertionError e) {
          problems.add(
              "the report could not be read: "
                  + e.getClass().getSimpleName()
                  + ": "
                  + e.getMessage());
        }
      }
      List<Object> checks = new ArrayList<>();
      for (int i = 0; i < statements.statements().size(); i++) {
        Named named = statements.statements().get(i);
        RecordResult record = i < records.size() ? records.get(i) : null;
        if (!records.isEmpty()) {
          problems.addAll(Expectations.judge(expected.get(i), record, rows));
        }
        long ms = log.checkMillis(i, named.name());
        List<String> limitations = record == null ? List.of() : record.limitationCodes();
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", named.name());
        c.put("title", named.title());
        c.put("durationSeconds", ms < 0 ? -1 : ms / 1000.0);
        c.put(
            "budget",
            limitations.contains("CHECK_TIMEOUT")
                ? "timed out"
                : ms > AssessmentRun.CHECK_BUDGET.toMillis()
                    ? "over budget"
                    : ms < 0 ? "not measured" : "within");
        c.put("result", record == null ? "no record" : Expectations.describe(record));
        c.put("limitations", limitations);
        checks.add(c);
      }
      m.put("checks", checks);
      m.put("counts", rows(rows));
      return finish(out, variant, m, problems);
    }
  }

  private static boolean finish(
      Path out, String variant, Map<String, Object> m, List<String> problems) throws IOException {
    m.put("problems", problems);
    m.put("verdict", problems.isEmpty() ? "passed" : "failed");
    Files.writeString(out.resolve(variant + "-runner.json"), Json.write(m), UTF_8);
    System.out.printf(
        "runner layout (%s): %s%n",
        variant, problems.isEmpty() ? "as expected" : "NOT as expected");
    for (String p : problems) {
      System.err.println("  " + p);
    }
    return problems.isEmpty();
  }

  /** The settings in effect, from the script's {@code docker compose config --format json}. */
  private static void settings(Path work, Map<String, Object> m) throws IOException {
    Path config = work.resolve("compose.json");
    if (Files.isRegularFile(config)) {
      m.put("settings", RunnerSettings.of(JsonTree.read(config)).tree());
    }
  }

  private static List<Object> rows(List<Row> rows) {
    List<Object> list = new ArrayList<>();
    for (Row r : rows) {
      Map<String, Object> rm = new LinkedHashMap<>();
      rm.put("statement", r.statement());
      rm.put("label", r.label());
      rm.put("pointer", r.pointer());
      rm.put("planted", r.planted());
      rm.put("reported", r.reported() == null ? -1 : r.reported());
      rm.put("ok", r.ok());
      list.add(rm);
    }
    return list;
  }

  /**
   * The order: the four statements (ids = their names) on the dataset as a manifest snapshot, each
   * file at its https URL on the test server.
   */
  static String order(Recorded recorded, StatementsFile statements, TestHttps server) {
    List<JsonValue> files = new ArrayList<>();
    for (RecordedFile f : recorded.files()) {
      Map<String, JsonValue> file = new LinkedHashMap<>();
      file.put("path", new JsonString(f.name()));
      file.put("url", new JsonString(server.url("/data/" + f.name())));
      files.add(new JsonObject(file));
    }
    Map<String, JsonValue> snapshot = new LinkedHashMap<>();
    snapshot.put("assetId", new JsonString(ASSET));
    snapshot.put("representationId", new JsonString(ASSET + "/gml"));
    snapshot.put(
        "snapshotId",
        new JsonString(
            ASSET + "/snapshots/" + recorded.size().id() + "-" + recorded.variant().id()));
    snapshot.put("location", new JsonObject(Map.of("files", new JsonArray(files))));
    List<JsonValue> list = new ArrayList<>();
    for (Named n : statements.statements()) {
      Map<String, JsonValue> s = new LinkedHashMap<>();
      s.put("id", new JsonString(n.name()));
      s.put("definition", n.statement().definition().toJson());
      s.put("parameters", n.statement().parameters());
      list.add(new JsonObject(s));
    }
    Map<String, JsonValue> order = new LinkedHashMap<>();
    order.put("format", new JsonString(ORDER_FORMAT));
    order.put("snapshot", new JsonObject(snapshot));
    order.put("statements", new JsonArray(list));
    return new String(Jcs.write(new JsonObject(order)).value(), UTF_8);
  }

  /** Waits for the script's go file. */
  private static Map<String, String> awaitGo(Path file) throws IOException, InterruptedException {
    long end = System.nanoTime() + START_LIMIT.toNanos();
    while (!Files.isRegularFile(file)) {
      if (System.nanoTime() > end) {
        return Map.of("STARTED", "false");
      }
      Thread.sleep(500);
    }
    Map<String, String> values = new HashMap<>();
    for (String line : Files.readAllLines(file, UTF_8)) {
      int eq = line.indexOf('=');
      if (eq > 0) {
        values.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
      }
    }
    return values;
  }

  /**
   * The runner container's cgroup directory in the host's cgroup tree: the directory whose name
   * contains the container's full id (systemd: {@code system.slice/docker-<id>.scope}, cgroupfs:
   * {@code docker/<id>}; on cgroup v1 the one of the memory controller).
   */
  static Optional<Path> cgroup(Path root, String containerId) {
    if (containerId.length() < 12 || !Files.isDirectory(root)) {
      return Optional.empty();
    }
    List<Path> level = List.of(root);
    for (int depth = 0; depth < 5 && !level.isEmpty(); depth++) {
      List<Path> next = new ArrayList<>();
      for (Path dir : level) {
        try (Stream<Path> children = Files.list(dir)) {
          for (Path p : (Iterable<Path>) children::iterator) {
            if (!Files.isDirectory(p)) {
              continue;
            }
            Path name = p.getFileName();
            if (name != null
                && name.toString().contains(containerId)
                && (Files.isRegularFile(p.resolve("memory.current"))
                    || Files.isRegularFile(p.resolve("memory.usage_in_bytes")))) {
              return Optional.of(p);
            }
            next.add(p);
          }
        } catch (IOException | UncheckedIOException e) {
          // a directory that cannot be listed is skipped
        }
      }
      level = next;
    }
    return Optional.empty();
  }

  private static double between(JsonValue job, String from, String to) {
    try {
      Optional<String> a = JsonTree.optionalString(job, from);
      Optional<String> b = JsonTree.optionalString(job, to);
      if (a.isEmpty() || b.isEmpty()) {
        return -1;
      }
      return (Instant.parse(b.get()).toEpochMilli() - Instant.parse(a.get()).toEpochMilli())
          / 1000.0;
    } catch (DateTimeParseException e) {
      return -1;
    }
  }

  private static double round(double seconds) {
    return Math.round(seconds * 1000) / 1000.0;
  }

  private static JsonObject parse(String body) {
    try {
      return JsonTree.parse(body.getBytes(UTF_8), "response");
    } catch (IllegalArgumentException e) {
      return new JsonObject(Map.of());
    }
  }

  private static void writeAtomically(Path file, String text) throws IOException {
    Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
    Files.writeString(tmp, text, UTF_8);
    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }

  /** The job API of {@code ofe serve} on the host's loopback. */
  private record Ofe(int port, TestGateway gateway) {

    boolean awaitReady(Duration limit) throws InterruptedException {
      long end = System.nanoTime() + limit.toNanos();
      while (System.nanoTime() < end) {
        try {
          if (send("GET", "/readyz", null, false).statusCode() == 200) {
            return true;
          }
        } catch (UncheckedIOException e) {
          // not listening yet
        }
        Thread.sleep(1000);
      }
      return false;
    }

    /** Polls the job until it has ended; a fresh token every time (they live five minutes). */
    @Nullable JsonObject await(String id, Duration limit) throws InterruptedException {
      long end = System.nanoTime() + limit.toNanos();
      while (System.nanoTime() < end) {
        HttpResponse<String> response = send("GET", "/v1/jobs/" + id, null, true);
        if (response.statusCode() == 200) {
          JsonObject job = parse(response.body());
          String status = JsonTree.optionalString(job, "/status").orElse("");
          if (!status.equals("queued") && !status.equals("running")) {
            return job;
          }
        }
        Thread.sleep(1000);
      }
      return null;
    }

    /** The records of the job's report, each with its evidence bytes, in statement order. */
    List<RecordResult> records(String id) {
      HttpResponse<String> report = send("GET", "/v1/jobs/" + id + "/report", null, true);
      if (report.statusCode() != 200) {
        throw new AssertionError("GET report answered " + report.statusCode());
      }
      byte[] jws = report.body().getBytes(UTF_8);
      JsonObject jwks = parse(send("GET", "/.well-known/jwks.json", null, false).body());
      List<JsonValue> keys = JsonTree.array(jwks, "/keys");
      if (keys.size() != 1) {
        throw new AssertionError("the OFE's JWKS holds " + keys.size() + " keys, expected 1");
      }
      JsonValue jwk = keys.getFirst();
      Validation<VerifiedReport> verified =
          ReportVerifier.verify(
              jws,
              InMemoryKeyLookup.of(
                  ISSUER,
                  JsonTree.string(jwk, "/kid"),
                  P256PublicKey.fromCoordinates(
                      JsonTree.string(jwk, "/x"), JsonTree.string(jwk, "/y"))));
      if (!verified.isValid()) {
        throw new AssertionError("the report does not verify: " + verified.violations());
      }
      FitnessReport body = verified.value().credential().offReport();
      Map<String, EvidenceItem> items = new HashMap<>();
      body.evidence().forEach(item -> items.put(item.id(), item));
      List<RecordResult> records = new ArrayList<>();
      for (AssertionRecord record : body.assertions()) {
        List<Evidence> evidence = new ArrayList<>();
        for (String evidenceId : record.evidence()) {
          EvidenceItem item = items.get(evidenceId);
          if (item == null) {
            throw new AssertionError("record " + record.id() + " names unknown evidence");
          }
          String hex = item.resource().digest().value();
          byte[] bytes = bytes(EVIDENCE_PATH + hex);
          if (!Digests.sha256(bytes).equals(item.resource().digest())) {
            throw new AssertionError(
                "evidence of record " + record.id() + " differs from its digest");
          }
          evidence.add(
              new Evidence(evidenceId, item.mediaType(), item.role(), item.description(), bytes));
        }
        records.add(
            new RecordResult(
                record.id(),
                record.definition(),
                record.result() == null ? null : record.result().outcome(),
                record.result() == null ? null : record.result().reason(),
                record.executionStatus(),
                record.value(),
                record.details(),
                record.limitations(),
                evidence));
      }
      return records;
    }

    private byte[] bytes(String path) {
      HttpRequest request =
          HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
              .timeout(Duration.ofMinutes(2))
              .GET()
              .build();
      try {
        HttpResponse<byte[]> response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
          throw new AssertionError("GET evidence answered " + response.statusCode());
        }
        return response.body();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }

    HttpResponse<String> send(String method, String path, @Nullable String body, boolean token) {
      HttpRequest.Builder request =
          HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
              .timeout(Duration.ofSeconds(60))
              .method(
                  method,
                  body == null
                      ? HttpRequest.BodyPublishers.noBody()
                      : HttpRequest.BodyPublishers.ofString(body));
      if (body != null) {
        request.header("Content-Type", "application/json");
      }
      if (token) {
        request.header("Authorization", "Bearer " + gateway.token("performance|runner-layout"));
      }
      try {
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }
  }
}
