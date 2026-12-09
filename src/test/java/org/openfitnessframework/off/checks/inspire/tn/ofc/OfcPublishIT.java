package org.openfitnessframework.off.checks.inspire.tn.ofc;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.e2e.Services;
import org.openfitnessframework.off.checks.inspire.tn.e2e.TestGateway;
import org.openfitnessframework.off.checks.inspire.tn.ofc.OfcHttpsFront.Forwarded;
import org.openfitnessframework.off.checks.inspire.tn.ofc.Publisher.Definition;
import org.openfitnessframework.off.checks.inspire.tn.ofc.Publisher.Release;
import org.openfitnessframework.off.checks.inspire.tn.ofc.Publisher.Run;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * PROJ-13 AC-11: the publisher against the real OFC, the pinned image ({@code ofc.version}) with
 * PostgreSQL and MinIO as the OFC's own test environment starts it ({@code
 * src/test/resources/ofc/compose.yml}), with the four definitions of the packaged plug-in JAR. The
 * OFC's gateway is a test gateway whose ES256 key is generated now; the OFC serves plain HTTP, so
 * the publisher talks to it through an HTTPS front with a CA generated now.
 *
 * <p>Three fresh OFC states: (1) empty: a token without the publisher role fails at {@code GET
 * v1/publisher} and sends nothing; then four {@code stored}, each downloading byte-identical; then
 * a second run lists four {@code held} and sends nothing. (2) partly filled: only the missing ones
 * are stored. (3) another publisher's document under one of the ids: {@code collision}, nothing
 * sent, the id named.
 *
 * <p>Needs Docker: runs only with {@code -Dofe.e2e.service=true}, which the CI job "Service path
 * (Docker)" sets; skipped otherwise.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OfcPublishIT {

  private static final Path COMPOSE = OpenApiContract.DIR.resolve("compose.yml");
  private static final String ISSUER = "https://gateway.test/";
  private static final String AUDIENCE = "off-catalogue-test";
  private static final String ROLE = "ofc:publish";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  private @Nullable TestGateway gateway;
  private Release release;
  private Path dir;

  @BeforeAll
  void setUp(@TempDir Path tmp) throws IOException {
    assumeTrue(
        Boolean.getBoolean("ofe.e2e.service"),
        "the real-OFC test needs Docker and runs in the CI job \"Service path (Docker)\""
            + " (.github/workflows/ci.yml); run it locally with ./mvnw verify"
            + " -Dofe.e2e.service=true");
    dir = tmp;
    Services.run(
        dir, Duration.ofSeconds(30), Map.of(), "docker", "info", "--format", "{{.ServerVersion}}");
    // The OFC container reaches the JWKS on the runner as host.docker.internal
    gateway = new TestGateway(ISSUER, AUDIENCE, InetAddress.getByName("0.0.0.0"));
    release =
        Publisher.fromJar(
            Files.createDirectories(dir.resolve("release")),
            Path.of(System.getProperty("plugin.jar", "target/plugin.jar")));
    assertThat(release.definitions()).hasSize(4);
  }

  @AfterAll
  void tearDown() {
    if (gateway != null) {
      gateway.close();
    }
  }

  /** One running OFC test environment with its HTTPS front. */
  private final class Ofc implements AutoCloseable {
    final int port;
    final Services services;
    final OfcHttpsFront front;
    final Path work;

    Ofc(String name) throws IOException {
      work = Files.createDirectories(dir.resolve(name));
      port = Services.freePort();
      services =
          new Services(
              work,
              "ofc-publish",
              List.of(COMPOSE),
              Map.of(
                  "OFC_VERSION", OpenApiContract.pinnedVersion(),
                  "OFC_PORT", Integer.toString(port),
                  "OFC_GATEWAY_JWKS_URL", gateway().jwksUrl("host.docker.internal")),
              port);
      services.up(Duration.ofMinutes(5));
      front = new OfcHttpsFront(Files.createDirectories(work.resolve("tls")), port);
      awaitReady();
    }

    private void awaitReady() {
      Instant deadline = Instant.now().plusSeconds(90);
      int status = -1;
      while (Instant.now().isBefore(deadline)) {
        status = get("/readyz").statusCode();
        if (status == 200) {
          return;
        }
        sleep(Duration.ofSeconds(2));
      }
      throw new AssertionError("the OFC is not ready: /readyz " + status + "\n" + services.logs());
    }

    Run publish(String subject, List<String> roles) {
      front.clear();
      return Publisher.run(
          work, release, front.baseUrl(), gateway().token(subject, roles), front.caPem(), 600);
    }

    List<String> sent() {
      return front.forwarded().stream().map(Forwarded::line).toList();
    }

    HttpResponse<byte[]> get(String path) {
      return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET());
    }

    /** Stores a document directly, as a publisher with the role. */
    void store(String subject, byte[] document) {
      String digest =
          Base64.getEncoder().encodeToString(HexFormat.of().parseHex(OfcStandIn.sha256(document)));
      HttpResponse<byte[]> response =
          send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/v1/definitions"))
                  .header("Content-Type", "application/json")
                  .header("Content-Digest", "sha-256=:" + digest + ":")
                  .header("Authorization", "Bearer " + gateway().token(subject, List.of(ROLE)))
                  .POST(HttpRequest.BodyPublishers.ofByteArray(document)));
      assertThat(response.statusCode())
          .as("direct upload: %s", new String(response.body(), UTF_8))
          .isEqualTo(201);
    }

    /** The digests the OFC holds under an id. */
    List<String> held(String id) {
      HttpResponse<byte[]> response =
          get(
              "/v1/artifacts?id="
                  + URLEncoder.encode(id, UTF_8).replace("+", "%20")
                  + "&limit=1000");
      assertThat(response.statusCode()).isEqualTo(200);
      List<String> digests = new ArrayList<>();
      for (JsonNode item : JSON.readTree(response.body()).path("items").values()) {
        digests.add(item.path("digest").path("value").asString());
      }
      return digests;
    }

    @Override
    public void close() {
      front.close();
      services.close();
    }
  }

  private TestGateway gateway() {
    if (gateway == null) {
      throw new IllegalStateException("no gateway");
    }
    return gateway;
  }

  private static HttpResponse<byte[]> send(HttpRequest.Builder request) {
    try {
      return HTTP.send(
          request.timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofByteArray());
    } catch (IOException e) {
      return new FailedResponse(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static void sleep(Duration duration) {
    try {
      Thread.sleep(duration);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private static String row(Definition d, String outcome) {
    return "| `" + d.id() + "` | " + d.version() + " | `" + d.sha256() + "` | " + outcome + " |";
  }

  @Test
  void emptyOfcThenSecondRun() throws IOException {
    try (Ofc ofc = new Ofc("empty")) {
      // A valid token without the publisher role: failed at GET v1/publisher, nothing sent
      Run noRole = ofc.publish("off-project-without-role", List.of());
      assertThat(noRole.code()).as(noRole.output()).isEqualTo(1);
      assertThat(noRole.stderr()).contains("no publisher role");
      assertThat(ofc.sent()).doesNotContain("POST /v1/definitions").contains("GET /v1/publisher");
      for (Definition d : release.definitions()) {
        assertThat(ofc.held(d.id())).isEmpty();
      }

      // Empty OFC: four stored, each downloading byte-identical
      Run first = ofc.publish("off-project", List.of(ROLE));
      assertThat(first.code()).as(first.output()).isZero();
      assertThat(ofc.sent()).filteredOn(l -> l.equals("POST /v1/definitions")).hasSize(4);
      assertThat(ofc.front.forwarded())
          .filteredOn(f -> f.path().equals("/v1/artifacts"))
          .noneMatch(Forwarded::authorized);
      for (Definition d : release.definitions()) {
        assertThat(first.stdout()).contains(row(d, "stored"));
        assertThat(ofc.held(d.id())).containsExactly(d.sha256());
        HttpResponse<byte[]> bytes = ofc.get("/artifacts/sha256/" + d.sha256());
        assertThat(bytes.statusCode()).isEqualTo(200);
        assertThat(bytes.body()).as(d.file() + " downloads byte-identical").isEqualTo(d.bytes());
      }

      // Second run: four held, nothing sent, the token not used
      Run second = ofc.publish("off-project", List.of(ROLE));
      assertThat(second.code()).as(second.output()).isZero();
      assertThat(ofc.sent()).containsOnly("GET /v1/artifacts");
      assertThat(ofc.front.forwarded()).noneMatch(Forwarded::authorized);
      for (Definition d : release.definitions()) {
        assertThat(second.stdout()).contains(row(d, "held"));
      }
      assertThat(second.stdout()).contains("nothing was sent");
    }
  }

  @Test
  void partlyFilledOfcGetsOnlyTheMissingOnes() throws IOException {
    try (Ofc ofc = new Ofc("partly")) {
      List<Definition> already = release.definitions().subList(0, 2);
      for (Definition d : already) {
        ofc.store("off-project", d.bytes());
      }

      Run run = ofc.publish("off-project", List.of(ROLE));

      assertThat(run.code()).as(run.output()).isZero();
      assertThat(ofc.sent()).filteredOn(l -> l.equals("POST /v1/definitions")).hasSize(2);
      for (Definition d : release.definitions()) {
        assertThat(run.stdout()).contains(row(d, already.contains(d) ? "held" : "stored"));
        assertThat(ofc.held(d.id())).containsExactly(d.sha256());
      }
    }
  }

  @Test
  void anotherPublishersDocumentIsACollision() throws IOException {
    try (Ofc ofc = new Ofc("collision")) {
      Definition taken = release.definitions().get(1);
      byte[] other = (new String(taken.bytes(), UTF_8) + "\n").getBytes(UTF_8);
      ofc.store("another-publisher", other);

      Run run = ofc.publish("off-project", List.of(ROLE));

      assertThat(run.code()).as(run.output()).isEqualTo(1);
      assertThat(ofc.sent()).containsOnly("GET /v1/artifacts");
      assertThat(run.stdout())
          .contains(row(taken, "collision"))
          .contains("collision: " + taken.id())
          .contains("OFC operator");
      for (Definition d : release.definitions()) {
        if (!d.id().equals(taken.id())) {
          assertThat(run.stdout()).contains(row(d, "not sent"));
          assertThat(ofc.held(d.id())).isEmpty();
        }
      }
    }
  }

  /** A connection failure while waiting for the OFC, answered as status -1. */
  private record FailedResponse(IOException cause) implements HttpResponse<byte[]> {
    @Override
    public int statusCode() {
      return -1;
    }

    @Override
    public HttpRequest request() {
      throw new UnsupportedOperationException(cause);
    }

    @Override
    public java.util.Optional<HttpResponse<byte[]>> previousResponse() {
      return java.util.Optional.empty();
    }

    @Override
    public java.net.http.HttpHeaders headers() {
      return java.net.http.HttpHeaders.of(Map.of(), (a, b) -> true);
    }

    @Override
    public byte[] body() {
      return new byte[0];
    }

    @Override
    public java.util.Optional<javax.net.ssl.SSLSession> sslSession() {
      return java.util.Optional.empty();
    }

    @Override
    public URI uri() {
      throw new UnsupportedOperationException(cause);
    }

    @Override
    public HttpClient.Version version() {
      return HttpClient.Version.HTTP_1_1;
    }
  }
}
