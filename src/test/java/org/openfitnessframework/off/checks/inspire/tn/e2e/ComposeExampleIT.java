package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openfitnessframework.off.core.canon.Digests;

/**
 * PROJ-11 AC-14, AC-15: the operator example {@code deploy/compose.yml}, started as an operator
 * would, from the released OFE image: a locally built JAR in a read-only plug-in directory, {@code
 * artifacts/} as the artifact directory, the JAR's SHA-256 as the allowlist entry and a signing key
 * the test generates with the image itself (uid 10001, mode 0600) as the Compose secret. A test
 * override file ({@code src/test/resources/compose/compose.example-test.yml}) adds only the test
 * values: issuer and gateway, the host network for the test's loopback servers and the test CA.
 *
 * <p>Then {@code /readyz} must answer 200 and the {@code valid} and {@code dangling-node} fixtures
 * must give the CLI path's records through the job API (AC-14). Started with an allowlist entry
 * that does not match the JAR, the services must not become ready and their logs must name {@code
 * PLUGIN_NOT_ALLOWED} (AC-15).
 *
 * <p>Needs Docker: runs only with {@code -Dofe.e2e.service=true} (CI job "Service path (Docker)"),
 * skipped otherwise with a message naming the job (EC-5).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ComposeExampleIT {

  private static final Path COMPOSE = Path.of("deploy", "compose.yml");
  private static final Path TEST_VALUES =
      Path.of("src", "test", "resources", "compose", "compose.example-test.yml");
  private static final String WRONG_ENTRY = "sha-256:" + "0".repeat(64);

  private @Nullable TestGateway gateway;
  private @Nullable TestHttps data;
  private @Nullable Services services;
  private CliRun cli;
  private Path work;
  private Map<String, String> environment;

  static Stream<E2e.Fixture> fixtures() {
    return Stream.of(E2e.fixture("valid"), E2e.fixture("dangling-node"));
  }

  @BeforeAll
  void startTheExample(@TempDir Path dir) throws Exception {
    ServicePathIT.assumeDocker(dir);
    work = dir;
    // The services run as uid 10001 and 10002: they must be able to read what the test mounts
    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
    cli = new CliRun(Files.createDirectories(dir.resolve("cli")));

    // The plug-in directory with the locally built JAR, and the artifact directory
    Path plugins = Files.createDirectories(dir.resolve("plugins"));
    Path jar = Path.of(E2e.property("plugin.jar"));
    Files.copy(jar, plugins.resolve(jar.getFileName().toString()));
    Path artifacts = dir.resolve("artifacts");
    Services.copyTree(E2e.ARTIFACTS, artifacts);
    readableByAll(plugins);
    readableByAll(artifacts);

    // The signing key, generated once with the image as the OFE's user, as the README shows
    Path keys = Files.createDirectories(dir.resolve("keys"));
    Files.setPosixFilePermissions(keys, PosixFilePermissions.fromString("rwxrwxrwx"));
    Services.run(
        dir,
        Duration.ofMinutes(5),
        Map.of(),
        "docker",
        "run",
        "--rm",
        "--network",
        "none",
        "--user",
        "10001:10001",
        "--volume",
        keys.toAbsolutePath() + ":/out",
        image(),
        "ofe",
        "keys",
        "generate",
        "--issuer",
        E2e.ISSUER,
        "--out",
        "/out/signing-key.jwk");

    gateway = new TestGateway();
    Map<String, Path> files = new LinkedHashMap<>();
    fixtures().forEach(f -> files.put("/data/" + f.name() + ".gml", f.data().toAbsolutePath()));
    data = new TestHttps(Files.createDirectories(dir.resolve("tls")), files);

    environment = new LinkedHashMap<>();
    environment.put("OFE_PLUGIN_SOURCE", plugins.toAbsolutePath().toString());
    environment.put("OFE_ARTIFACT_SOURCE", artifacts.toAbsolutePath().toString());
    environment.put("OFE_PLUGIN_ALLOWLIST", "sha-256:" + Digests.sha256(E2e.read(jar)).value());
    environment.put(
        "OFE_SIGNING_KEY_SOURCE", keys.resolve("signing-key.jwk").toAbsolutePath().toString());
    environment.put("OFE_GATEWAY_JWKS_URL", gateway.jwksUrl());
    environment.put("OFE_E2E_CA_FILE", data.caPem().toAbsolutePath().toString());

    // AC-14: the example as written, with the test values laid over it
    int port = Services.freePort();
    environment.put("OFE_PORT", Integer.toString(port));
    services = new Services(dir, "example", List.of(COMPOSE, TEST_VALUES), environment, port);
    services.up(Duration.ofMinutes(4));
    services.awaitReady(Duration.ofMinutes(4));
  }

  @AfterAll
  void stopTheExample() {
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

  /** The image of the example, which must be the released OFE image of the pinned version. */
  private static String image() throws IOException {
    String expected = "ghcr.io/open-fitness-framework/off-engine:" + E2e.property("ofe.version");
    assertThat(Files.readString(COMPOSE)).contains("image: " + expected);
    return expected;
  }

  private static void readableByAll(Path root) throws IOException {
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path p : (Iterable<Path>) paths::iterator) {
        Files.setPosixFilePermissions(
            p, PosixFilePermissions.fromString(Files.isDirectory(p) ? "rwxr-xr-x" : "rw-r--r--"));
      }
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("fixtures")
  void theExampleGivesTheRecordsOfTheCliPath(E2e.Fixture fixture) {
    assertThat(Objects.requireNonNull(services).readyStatus()).isEqualTo(200);
    services.assertTheJobApiGivesTheRecordsOfTheCliPath(
        fixture, cli, Objects.requireNonNull(gateway), Objects.requireNonNull(data));
  }

  @Test
  void aWrongAllowlistEntryKeepsTheServicesFromBecomingReady() throws Exception {
    Map<String, String> wrong = new LinkedHashMap<>(environment);
    wrong.put("OFE_PLUGIN_ALLOWLIST", WRONG_ENTRY);
    int port = Services.freePort();
    wrong.put("OFE_PORT", Integer.toString(port));
    try (Services refused =
        new Services(work, "example-refused", List.of(COMPOSE, TEST_VALUES), wrong, port)) {
      Services.Result up = refused.tryUp(Duration.ofSeconds(90));
      assertThat(up.code()).as("docker compose up --wait:%n%s", up.output()).isNotZero();
      assertThat(refused.readyStatus()).as("/readyz").isNotEqualTo(200);
      assertThat(refused.logs()).contains("PLUGIN_NOT_ALLOWED");
    }
  }
}
