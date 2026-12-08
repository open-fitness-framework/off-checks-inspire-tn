package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.canon.Jcs;
import org.openfitnessframework.off.core.jose.VerifiedReport;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * PROJ-9 AC-13 to AC-15: the service path. Builds the derived image ({@code
 * deploy/derived-image/Dockerfile}) with the packaged plug-in JAR, starts {@code ofe serve} and
 * {@code ofe runner} from it with {@code deploy/compose.e2e.yml}, waits for {@code /readyz} 200
 * (OFE and runner agree on the registry), assesses the {@code valid} and {@code dangling-node}
 * fixtures through the job API with the example profile, and checks that their reports verify and
 * evaluate like the CLI path's (AC-10, AC-11) and carry the same records except ids, times and
 * signatures.
 *
 * <p>Needs Docker: runs only with {@code -Dofe.e2e.service=true}, which the CI job "Service path
 * (Docker)" in {@code .github/workflows/ci.yml} sets; skipped otherwise (EC-3). The gateway JWKS,
 * the token, the HTTPS test CA and the OFE's signing key are all generated at test time.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ServicePathIT {

  static final String CI_JOB = "Service path (Docker)";
  private static final String IMAGE = "off-checks-inspire-tn-e2e:local";
  private static final Path DOCKERFILE = Path.of("deploy", "derived-image", "Dockerfile");
  private static final Path COMPOSE = Path.of("deploy", "compose.e2e.yml");
  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  private @Nullable TestGateway gateway;
  private @Nullable TestHttps data;
  private @Nullable String project;
  private final Map<String, String> environment = new LinkedHashMap<>();
  private int port;
  private CliRun cli;
  private Reports cliReports;
  private ArtifactRef method;
  private Path work;

  static Stream<E2e.Fixture> fixtures() {
    return Stream.of(E2e.fixture("valid"), E2e.fixture("dangling-node"));
  }

  @BeforeAll
  void startTheServices(@TempDir Path dir) throws Exception {
    assumeTrue(
        Boolean.getBoolean("ofe.e2e.service"),
        "the service path needs Docker and runs in the CI job \""
            + CI_JOB
            + "\" (.github/workflows/ci.yml); run it locally with ./mvnw verify"
            + " -Dofe.e2e.service=true");
    work = dir;
    run(dir, Duration.ofSeconds(30), "docker", "info", "--format", "{{.ServerVersion}}");

    // The CLI path for the same fixtures: the records to compare with
    cli = new CliRun(Files.createDirectories(dir.resolve("cli")));
    cliReports = Reports.fromJwks(cli.jwks());
    method = cli.ofe().method();

    // AC-13: the derived image from a minimal build context (the plug-in JAR and artifacts/)
    Path context = Files.createDirectories(dir.resolve("context"));
    Files.copy(Path.of(E2e.property("plugin.jar")), context.resolve("off-checks-inspire-tn.jar"));
    copyTree(E2e.ARTIFACTS, context.resolve("artifacts"));
    run(
        dir,
        Duration.ofMinutes(10),
        "docker",
        "build",
        "--file",
        DOCKERFILE.toAbsolutePath().toString(),
        "--build-arg",
        "PLUGIN_JAR=off-checks-inspire-tn.jar",
        "--tag",
        IMAGE,
        context.toString());

    // The test gateway (JWKS on loopback) and the HTTPS data server with a test CA
    gateway = new TestGateway();
    Map<String, Path> files = new LinkedHashMap<>();
    fixtures().forEach(f -> files.put("/data/" + f.name() + ".gml", f.data().toAbsolutePath()));
    data = new TestHttps(Files.createDirectories(dir.resolve("tls")), files);

    // AC-14: serve and runner from the derived image
    port = freePort();
    project = "e2e-" + UUID.randomUUID().toString().substring(0, 8);
    environment.put("IMAGE", IMAGE);
    environment.put("OFE_PORT", Integer.toString(port));
    environment.put("OFE_GATEWAY_JWKS_URL", gateway.jwksUrl());
    environment.put("OFE_E2E_CA_FILE", data.caPem().toAbsolutePath().toString());
    compose(Duration.ofMinutes(5), "up", "--detach", "--wait", "--wait-timeout", "240");
    awaitReady();

    // AC-13: the image's plug-in directory holds the plug-in (the OFE lists its four checks)
    String listed =
        compose(Duration.ofMinutes(2), "exec", "-T", "ofe", "ofe", "checks", "list", "--json");
    String jarSha256 = Digests.sha256(E2e.read(Path.of(E2e.property("plugin.jar")))).value();
    JsonValue checks =
        Objects.requireNonNull(
            ((JsonObject) OffJson.parse(checksJson(listed).getBytes(UTF_8)).value())
                .members()
                .get("checks"));
    List<String> fromPlugin = new ArrayList<>();
    for (JsonValue check : ((JsonArray) checks).elements()) {
      if (text(check, "source").equals("plug-in")) {
        assertThat(text(check, "jar")).isEqualTo("off-checks-inspire-tn.jar");
        assertThat(text(((JsonObject) check).members().get("jarDigest"), "value"))
            .isEqualTo(jarSha256);
        fromPlugin.add(text(check, "id"));
      }
    }
    assertThat(fromPlugin).as("plug-in checks in the derived image").hasSize(4);
  }

  @AfterAll
  void stopTheServices() {
    try {
      if (project != null) {
        try {
          Path logs = work.resolve("compose.log");
          compose(Duration.ofMinutes(1), "logs", "--no-color");
          if (Files.exists(logs)) {
            System.out.println(Files.readString(logs));
          }
        } catch (RuntimeException | AssertionError | IOException e) {
          System.out.println("compose logs failed: " + e.getMessage());
        }
        compose(Duration.ofMinutes(2), "down", "--volumes", "--timeout", "10");
      }
    } finally {
      if (gateway != null) {
        gateway.close();
      }
      if (data != null) {
        data.close();
      }
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fixtures")
  void theJobApiGivesTheRecordsOfTheCliPath(E2e.Fixture fixture) throws Exception {
    // The CLI path
    byte[] cliJws = cli.assess(fixture).jws();
    VerifiedReport cliReport = cliReports.verify(cliJws);

    // The service path
    String token = Objects.requireNonNull(gateway).token("github|e2e");
    HttpResponse<String> submitted = send("POST", "/v1/jobs", order(fixture), token);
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

  // ---------------------------------------------------------------------------------- helpers

  /** The JSON document of {@code checks list --json} among the command's output lines. */
  private static String checksJson(String output) {
    return output
        .lines()
        .filter(l -> l.startsWith("{\"checks\":"))
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("no checks list in:\n" + output));
  }

  private String order(E2e.Fixture fixture) {
    String url = Objects.requireNonNull(data).url("/data/" + fixture.name() + ".gml");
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

  private static String text(@Nullable JsonValue object, String name) {
    JsonValue value = ((JsonObject) Objects.requireNonNull(object, name)).members().get(name);
    return value instanceof JsonString s ? s.value() : String.valueOf(value);
  }

  /** Polls until the job has finished (at most five minutes). */
  private JsonValue await(String id, String token) throws InterruptedException {
    long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
    while (System.nanoTime() < end) {
      HttpResponse<String> response = send("GET", "/v1/jobs/" + id, null, token);
      assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
      JsonValue job = OffJson.parse(response.body().getBytes(UTF_8)).value();
      String status = text(job, "status");
      if (!status.equals("queued") && !status.equals("running")) {
        return job;
      }
      Thread.sleep(500);
    }
    throw new AssertionError("job " + id + " did not finish");
  }

  private void awaitReady() throws InterruptedException {
    long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(4);
    int last = -1;
    while (System.nanoTime() < end) {
      try {
        last = send("GET", "/readyz", null, null).statusCode();
        if (last == 200) {
          return;
        }
      } catch (UncheckedIOException e) {
        // not listening yet
      }
      Thread.sleep(1000);
    }
    throw new AssertionError("/readyz did not answer 200 (last status " + last + ")");
  }

  private HttpResponse<String> send(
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

  private String compose(Duration timeout, String... args) {
    List<String> command = new ArrayList<>();
    command.add("docker");
    command.add("compose");
    command.add("--project-name");
    command.add(Objects.requireNonNull(project));
    command.add("--file");
    command.add(COMPOSE.toAbsolutePath().toString());
    command.addAll(List.of(args));
    String output = run(work, timeout, command.toArray(String[]::new));
    if (args[0].equals("logs")) {
      try {
        Files.writeString(work.resolve("compose.log"), output, UTF_8);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return output;
  }

  /** Runs a command with the Compose environment; fails with its output unless it exits 0. */
  private String run(Path dir, Duration timeout, String... command) {
    try {
      Path log = Files.createTempFile(dir, "command", ".log");
      ProcessBuilder builder =
          new ProcessBuilder(command)
              .directory(dir.toFile())
              .redirectErrorStream(true)
              .redirectOutput(log.toFile());
      builder.environment().putAll(environment);
      Process process = builder.start();
      if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new AssertionError(
            String.join(" ", command) + " timed out:\n" + Files.readString(log, UTF_8));
      }
      String output = Files.readString(log, UTF_8);
      Files.delete(log);
      if (process.exitValue() != 0) {
        throw new AssertionError(
            String.join(" ", command) + " exited " + process.exitValue() + ":\n" + output);
      }
      return output;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static void copyTree(Path from, Path to) throws IOException {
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

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }
}
