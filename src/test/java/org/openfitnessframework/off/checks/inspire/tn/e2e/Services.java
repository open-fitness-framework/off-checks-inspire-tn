package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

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
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.canon.Jcs;
import org.openfitnessframework.off.core.jose.VerifiedReport;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * One Compose project of {@code ofe serve} and {@code ofe runner} on the host's loopback, as the
 * service path tests start it (PROJ-9 {@code ServicePathIT}, PROJ-11 {@code ComposeExampleIT}):
 * Compose commands with the project's environment, the job API, and the comparison of a job's
 * report with the CLI path's. PROJ-13's {@code OfcPublishIT} uses its Compose commands for the OFC
 * test environment.
 */
public final class Services implements AutoCloseable {

  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  /**
   * The result of a command.
   *
   * @param code the exit code, or -1 if it timed out
   * @param output standard output and error
   */
  public record Result(int code, String output) {}

  private final Path work;
  private final List<Path> files;
  private final String project;
  private final Map<String, String> environment;
  private final int port;
  private boolean started;

  /**
   * A project that is not started yet.
   *
   * @param work the working directory of the commands (logs go there)
   * @param prefix the project name's prefix
   * @param files the Compose files, in order
   * @param environment the variables the Compose files need
   * @param port the port {@code ofe serve} listens on (loopback of the host)
   */
  public Services(
      Path work, String prefix, List<Path> files, Map<String, String> environment, int port) {
    this.work = work;
    this.files = List.copyOf(files);
    this.project = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    this.environment = new LinkedHashMap<>(environment);
    this.port = port;
  }

  /**
   * Starts the services and waits until Compose reports them healthy.
   *
   * @param timeout how long {@code docker compose up --wait} may take
   */
  public void up(Duration timeout) {
    started = true;
    compose(
        timeout.plusMinutes(1),
        "up",
        "--detach",
        "--wait",
        "--wait-timeout",
        Long.toString(timeout.toSeconds()));
  }

  /**
   * Starts the services without failing when they do not become healthy.
   *
   * @param timeout how long {@code docker compose up --wait} may take
   * @return Compose's exit and output
   */
  Result tryUp(Duration timeout) {
    started = true;
    return composeResult(
        timeout.plusMinutes(1),
        "up",
        "--detach",
        "--wait",
        "--wait-timeout",
        Long.toString(timeout.toSeconds()));
  }

  /**
   * A Compose command of this project; fails unless it exits 0.
   *
   * @param timeout the time limit
   * @param args the arguments after {@code docker compose --project-name … --file …}
   * @return its output
   */
  public String compose(Duration timeout, String... args) {
    Result result = composeResult(timeout, args);
    if (result.code() != 0) {
      throw new AssertionError(
          "docker compose "
              + String.join(" ", args)
              + " exited "
              + result.code()
              + ":\n"
              + result.output());
    }
    return result.output();
  }

  /**
   * A Compose command of this project, whatever its exit.
   *
   * @param timeout the time limit
   * @param args the arguments after {@code docker compose --project-name … --file …}
   * @return its exit and output
   */
  public Result composeResult(Duration timeout, String... args) {
    List<String> command = new ArrayList<>(List.of("docker", "compose", "--project-name", project));
    for (Path file : files) {
      command.add("--file");
      command.add(file.toAbsolutePath().toString());
    }
    command.addAll(List.of(args));
    return execute(work, timeout, environment, command.toArray(String[]::new));
  }

  /**
   * The logs of both services.
   *
   * @return the logs, without colours
   */
  public String logs() {
    return composeResult(Duration.ofMinutes(1), "logs", "--no-color").output();
  }

  /**
   * Waits until {@code /readyz} answers 200.
   *
   * @param timeout the time limit
   * @throws InterruptedException if interrupted
   */
  void awaitReady(Duration timeout) throws InterruptedException {
    long end = System.nanoTime() + timeout.toNanos();
    int last = -1;
    while (System.nanoTime() < end) {
      last = readyStatus();
      if (last == 200) {
        return;
      }
      Thread.sleep(1000);
    }
    throw new AssertionError("/readyz did not answer 200 (last status " + last + ")");
  }

  /**
   * The status of {@code /readyz}.
   *
   * @return the HTTP status, or -1 if nothing listens
   */
  int readyStatus() {
    try {
      return send("GET", "/readyz", null, null).statusCode();
    } catch (UncheckedIOException e) {
      return -1;
    }
  }

  /**
   * Assesses a fixture through the job API and the CLI path, and compares the two (PROJ-9 AC-15):
   * the job succeeds, its report verifies and evaluates as the CLI path's, with the same records
   * except ids, times and signatures.
   *
   * @param fixture the fixture
   * @param cli the CLI path
   * @param gateway the test gateway
   * @param data the HTTPS data server, serving the fixture at {@code /data/<name>.gml}
   */
  void assertTheJobApiGivesTheRecordsOfTheCliPath(
      E2e.Fixture fixture, CliRun cli, TestGateway gateway, TestHttps data) {
    ArtifactRef method = cli.ofe().method();
    VerifiedReport cliReport = Reports.fromJwks(cli.jwks()).verify(cli.assess(fixture).jws());

    String token = gateway.token("github|e2e");
    HttpResponse<String> submitted = send("POST", "/v1/jobs", order(data, fixture), token);
    assertThat(submitted.statusCode()).as(submitted.body()).isEqualTo(202);
    String id = text(OffJson.parse(submitted.body().getBytes(UTF_8)).value(), "id");
    JsonValue job = await(id, token);
    assertThat(text(job, "status")).as(job.toString()).isEqualTo("succeeded");
    HttpResponse<String> report = send("GET", "/v1/jobs/" + id + "/report", null, token);
    assertThat(report.statusCode()).isEqualTo(200);
    byte[] jws = report.body().getBytes(UTF_8);

    HttpResponse<String> jwks = send("GET", "/.well-known/jwks.json", null, null);
    assertThat(jwks.statusCode()).isEqualTo(200);
    Reports serviceReports = Reports.fromJwks(jwks.body().getBytes(UTF_8));
    VerifiedReport verified = serviceReports.verify(jws);
    CliPathIT.assertRecordPerRequirement(verified);
    CliPathIT.assertDecision(serviceReports.evaluate(jws, verified, method), fixture);

    assertThat(Reports.comparableRecords(verified)).isEqualTo(Reports.comparableRecords(cliReport));
  }

  private static String order(TestHttps data, E2e.Fixture fixture) {
    String url = data.url("/data/" + fixture.name() + ".gml");
    return "{\"format\":\"https://open-fitness-framework.org/ofe/order/v1\","
        + "\"snapshot\":{\"assetId\":\""
        + CliRun.ASSET_ID
        + "\",\"representationId\":\""
        + CliRun.REPRESENTATION_ID
        + "\",\"snapshotId\":\""
        + CliRun.snapshotId(fixture)
        + "\",\"location\":{\"url\":\""
        + url
        + "\"}},\"profile\":"
        + new String(Jcs.write(E2e.profileRef().toJson()).value(), UTF_8)
        + "}";
  }

  /**
   * A member of a JSON object as text.
   *
   * @param object the object
   * @param name the member
   * @return a string's value, otherwise the JSON
   */
  static String text(@Nullable JsonValue object, String name) {
    JsonValue value = ((JsonObject) Objects.requireNonNull(object, name)).members().get(name);
    return value instanceof JsonString s ? s.value() : String.valueOf(value);
  }

  /** Polls until the job has finished (at most five minutes). */
  private JsonValue await(String id, String token) {
    long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
    while (System.nanoTime() < end) {
      HttpResponse<String> response = send("GET", "/v1/jobs/" + id, null, token);
      assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
      JsonValue job = OffJson.parse(response.body().getBytes(UTF_8)).value();
      String status = text(job, "status");
      if (!status.equals("queued") && !status.equals("running")) {
        return job;
      }
      try {
        Thread.sleep(500);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }
    throw new AssertionError("job " + id + " did not finish");
  }

  /**
   * One request to {@code ofe serve}.
   *
   * @param method the HTTP method
   * @param path the path
   * @param body a JSON body, or {@code null}
   * @param token a bearer token, or {@code null}
   * @return the response
   */
  HttpResponse<String> send(
      String method, String path, @Nullable String body, @Nullable String token) {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(30))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header("Content-Type", "application/json");
    }
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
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

  /** Prints the logs of both services and removes the project with its volumes. */
  @Override
  public void close() {
    if (!started) {
      return;
    }
    try {
      System.out.println("--- docker compose logs of " + project + "\n" + logs());
    } catch (RuntimeException | AssertionError e) {
      System.out.println("compose logs failed: " + e.getMessage());
    }
    compose(Duration.ofMinutes(2), "down", "--volumes", "--timeout", "10");
  }

  /**
   * Runs a command; fails with its output unless it exits 0.
   *
   * @param dir the working directory
   * @param timeout the time limit
   * @param environment additional variables
   * @param command the command
   * @return its output
   */
  public static String run(
      Path dir, Duration timeout, Map<String, String> environment, String... command) {
    Result result = execute(dir, timeout, environment, command);
    if (result.code() != 0) {
      throw new AssertionError(
          String.join(" ", command) + " exited " + result.code() + ":\n" + result.output());
    }
    return result.output();
  }

  private static Result execute(
      Path dir, Duration timeout, Map<String, String> environment, String... command) {
    try {
      Path log = Files.createTempFile(dir, "command", ".log");
      ProcessBuilder builder =
          new ProcessBuilder(command)
              .directory(dir.toFile())
              .redirectErrorStream(true)
              .redirectOutput(log.toFile());
      builder.environment().putAll(environment);
      Process process = builder.start();
      boolean finished = process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS);
      if (!finished) {
        process.destroyForcibly();
        process.waitFor(30, TimeUnit.SECONDS);
      }
      String output = Files.readString(log, UTF_8);
      Files.delete(log);
      return new Result(finished ? process.exitValue() : -1, output);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /**
   * Copies a directory tree.
   *
   * @param from the source
   * @param to the target, created
   * @throws IOException if copying fails
   */
  static void copyTree(Path from, Path to) throws IOException {
    try (Stream<Path> paths = Files.walk(from)) {
      for (Path p : (Iterable<Path>) paths::iterator) {
        Path target = to.resolve(from.relativize(p).toString());
        if (Files.isDirectory(p)) {
          Files.createDirectories(target);
        } else {
          Files.copy(p, target);
        }
      }
    }
  }

  /**
   * A free port on the loopback interface.
   *
   * @return the port
   * @throws IOException if no socket can be opened
   */
  public static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }
}
