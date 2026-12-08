package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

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

  private @Nullable TestGateway gateway;
  private @Nullable TestHttps data;
  private @Nullable Services services;
  private CliRun cli;

  static Stream<E2e.Fixture> fixtures() {
    return Stream.of(E2e.fixture("valid"), E2e.fixture("dangling-node"));
  }

  /**
   * Skips the test unless the service path is asked for (EC-3), and checks that Docker answers.
   *
   * @param dir the working directory
   */
  static void assumeDocker(Path dir) {
    assumeTrue(
        Boolean.getBoolean("ofe.e2e.service"),
        "the service path needs Docker and runs in the CI job \""
            + CI_JOB
            + "\" (.github/workflows/ci.yml); run it locally with ./mvnw verify"
            + " -Dofe.e2e.service=true");
    Services.run(
        dir, Duration.ofSeconds(30), Map.of(), "docker", "info", "--format", "{{.ServerVersion}}");
  }

  @BeforeAll
  void startTheServices(@TempDir Path dir) throws Exception {
    assumeDocker(dir);

    // The CLI path for the same fixtures: the records to compare with
    cli = new CliRun(Files.createDirectories(dir.resolve("cli")));

    // AC-13: the derived image from a minimal build context (the plug-in JAR and artifacts/)
    Path context = Files.createDirectories(dir.resolve("context"));
    Files.copy(Path.of(E2e.property("plugin.jar")), context.resolve("off-checks-inspire-tn.jar"));
    Services.copyTree(E2e.ARTIFACTS, context.resolve("artifacts"));
    Services.run(
        dir,
        Duration.ofMinutes(10),
        Map.of(),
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
    int port = Services.freePort();
    Map<String, String> environment = new LinkedHashMap<>();
    environment.put("IMAGE", IMAGE);
    environment.put("OFE_PORT", Integer.toString(port));
    environment.put("OFE_GATEWAY_JWKS_URL", gateway.jwksUrl());
    environment.put("OFE_E2E_CA_FILE", data.caPem().toAbsolutePath().toString());
    services = new Services(dir, "e2e", List.of(COMPOSE), environment, port);
    services.up(Duration.ofMinutes(4));
    services.awaitReady(Duration.ofMinutes(4));

    // AC-13: the image's plug-in directory holds the plug-in (the OFE lists its four checks)
    String listed =
        services.compose(
            Duration.ofMinutes(2), "exec", "-T", "ofe", "ofe", "checks", "list", "--json");
    String jarSha256 = Digests.sha256(E2e.read(Path.of(E2e.property("plugin.jar")))).value();
    JsonValue checks =
        Objects.requireNonNull(
            ((JsonObject) OffJson.parse(checksJson(listed).getBytes(UTF_8)).value())
                .members()
                .get("checks"));
    List<String> fromPlugin = new ArrayList<>();
    for (JsonValue check : ((JsonArray) checks).elements()) {
      if (Services.text(check, "source").equals("plug-in")) {
        assertThat(Services.text(check, "jar")).isEqualTo("off-checks-inspire-tn.jar");
        assertThat(Services.text(((JsonObject) check).members().get("jarDigest"), "value"))
            .isEqualTo(jarSha256);
        fromPlugin.add(Services.text(check, "id"));
      }
    }
    assertThat(fromPlugin).as("plug-in checks in the derived image").hasSize(4);
  }

  @AfterAll
  void stopTheServices() {
    try {
      if (services != null) {
        services.close();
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
  void theJobApiGivesTheRecordsOfTheCliPath(E2e.Fixture fixture) {
    Objects.requireNonNull(services)
        .assertTheJobApiGivesTheRecordsOfTheCliPath(
            fixture, cli, Objects.requireNonNull(gateway), Objects.requireNonNull(data));
  }

  /**
   * The JSON document of {@code checks list --json} among the command's output lines.
   *
   * @param output the output
   * @return the JSON line
   */
  static String checksJson(String output) {
    return output
        .lines()
        .filter(l -> l.startsWith("{\"checks\":"))
        .reduce((first, second) -> second)
        .orElseThrow(() -> new AssertionError("no checks list in:\n" + output));
  }
}
