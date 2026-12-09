package org.openfitnessframework.off.checks.inspire.tn.ofc;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.ofc.OfcStandIn.Answer;
import org.openfitnessframework.off.checks.inspire.tn.ofc.OfcStandIn.Request;
import org.openfitnessframework.off.checks.inspire.tn.ofc.Publisher.Definition;
import org.openfitnessframework.off.checks.inspire.tn.ofc.Publisher.Release;
import org.openfitnessframework.off.checks.inspire.tn.ofc.Publisher.Run;

/**
 * PROJ-13 AC-12 (and AC-1 to AC-7 through it): the publisher against a stand-in OFC over HTTPS,
 * every request and answer checked against the pinned OFC version's {@code openapi.yaml}. The
 * publisher runs as a process, as in the workflow; the release files are the four definitions of
 * the source tree, an SBOM and {@code SHA256SUMS}.
 */
class OfcPublishTest {

  private static OpenApiContract contract;

  @TempDir Path dir;
  private OfcStandIn ofc;
  private Release release;
  private Path work;

  @BeforeAll
  static void readTheContract() {
    contract = OpenApiContract.pinned();
  }

  @BeforeEach
  void start() throws IOException {
    ofc = new OfcStandIn(Files.createDirectories(dir.resolve("tls")), contract);
    release = Publisher.fromSources(Files.createDirectories(dir.resolve("release")));
    work = Files.createDirectories(dir.resolve("work"));
  }

  @AfterEach
  void stop() {
    List<String> violations = ofc.violations();
    ofc.close();
    assertThat(violations).as("requests and answers against the OFC's openapi.yaml").isEmpty();
  }

  private Run publish(@Nullable String token) {
    return Publisher.run(work, release, ofc.baseUrl(), token, ofc.caPem(), 600);
  }

  private List<String> lines(String method, String path) {
    return ofc.requests().stream()
        .filter(r -> r.method().equals(method) && r.path().equals(path))
        .map(Request::line)
        .toList();
  }

  @Test
  void emptyOfcStoresTheFourDefinitionsInIdOrder() {
    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).as(run.output()).isZero();
    assertThat(release.definitions()).hasSize(4);
    List<Request> posts =
        ofc.requests().stream().filter(r -> r.line().equals("POST /v1/definitions")).toList();
    assertThat(posts)
        .extracting(r -> new String(r.body(), UTF_8))
        .containsExactlyElementsOf(
            release.definitions().stream().map(d -> new String(d.bytes(), UTF_8)).toList());
    for (Request post : posts) {
      assertThat(post.headers()).containsEntry("content-type", "application/json");
      assertThat(post.headers())
          .containsEntry(
              "content-digest",
              "sha-256=:"
                  + Base64.getEncoder()
                      .encodeToString(HexFormat.of().parseHex(OfcStandIn.sha256(post.body())))
                  + ":");
      assertThat(post.headers()).containsEntry("authorization", "Bearer " + OfcStandIn.TOKEN);
    }
    // Look-ups first, without the token; then the token check; then the uploads
    List<String> order = ofc.requests().stream().map(Request::line).toList();
    assertThat(order.subList(0, 4)).containsOnly("GET /v1/artifacts");
    assertThat(order.get(4)).isEqualTo("GET /v1/publisher");
    assertThat(ofc.requests())
        .filteredOn(r -> r.line().equals("GET /v1/artifacts"))
        .noneMatch(Request::authorized);
    for (Definition d : release.definitions()) {
      assertThat(ofc.digests(d.id())).containsExactly(d.sha256());
      assertThat(run.stdout())
          .contains("| `" + d.id() + "` | " + d.version() + " | `" + d.sha256() + "` | stored |");
    }
    assertThat(run.stdout()).contains("**Result:** published: 4 stored, 0 already held");
    assertThat(run.output()).doesNotContain(OfcStandIn.TOKEN).doesNotContain("parameterSchema");
  }

  @Test
  void secondRunListsAllHeldAndSendsNothing() {
    assertThat(publish(OfcStandIn.TOKEN).code()).isZero();
    ofc.clearRequests();

    Run second = publish(OfcStandIn.TOKEN);

    assertThat(second.code()).as(second.output()).isZero();
    assertThat(ofc.requests()).extracting(Request::line).containsOnly("GET /v1/artifacts");
    assertThat(ofc.requests()).noneMatch(Request::authorized);
    for (Definition d : release.definitions()) {
      assertThat(second.stdout())
          .contains("| `" + d.id() + "` | " + d.version() + " | `" + d.sha256() + "` | held |");
    }
    assertThat(second.stdout()).contains("0 stored, 4 already held; nothing was sent");
  }

  @Test
  void partlyFilledSendsOnlyTheMissingOnesAndFollowsPages() {
    Definition first = release.definitions().get(0);
    ofc.hold(first.id(), "{\"type\":\"AssertionDefinition\",\"version\":\"0.9\"}".getBytes(UTF_8));
    ofc.hold(first.id(), first.bytes());
    ofc.pageSize(1);

    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).as(run.output()).isZero();
    assertThat(lines("POST", "/v1/definitions")).hasSize(3);
    assertThat(ofc.requests())
        .filteredOn(r -> r.line().equals("GET /v1/artifacts") && r.query().containsKey("cursor"))
        .isNotEmpty();
    assertThat(run.stdout())
        .contains("| `" + first.id() + "` | 1.0 | `" + first.sha256() + "` | held |");
  }

  @Test
  void collisionSendsNothingAndNamesTheId() {
    Definition taken = release.definitions().get(2);
    ofc.hold(taken.id(), (new String(taken.bytes(), UTF_8) + "\n").getBytes(UTF_8));

    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).isEqualTo(1);
    assertThat(ofc.requests()).extracting(Request::line).containsOnly("GET /v1/artifacts");
    assertThat(ofc.requests()).noneMatch(Request::authorized);
    assertThat(run.stdout())
        .contains("| `" + taken.id() + "` | 1.0 | `" + taken.sha256() + "` | collision |")
        .contains("not sent")
        .contains("collision: " + taken.id())
        .contains("OFC operator")
        .contains("new version");
  }

  @Test
  void tokenWithoutThePublisherRoleFailsBeforeSending() {
    Run run = publish(OfcStandIn.NO_ROLE_TOKEN);

    assertThat(run.code()).isEqualTo(1);
    assertThat(lines("GET", "/v1/publisher")).hasSize(1);
    assertThat(lines("POST", "/v1/definitions")).isEmpty();
    assertThat(run.stderr()).contains("no publisher role");
  }

  @Test
  void refusedTokenFailsBeforeSending() {
    Run run = publish("a-token-the-ofc-refuses");

    assertThat(run.code()).isEqualTo(1);
    assertThat(lines("POST", "/v1/definitions")).isEmpty();
    assertThat(run.stderr()).contains("GET v1/publisher): 401 AUTHENTICATION_FAILED");
    assertThat(run.output()).doesNotContain("a-token-the-ofc-refuses");
  }

  @Test
  void serviceUnavailableWithRetryAfterThenSuccess() {
    AtomicInteger posts = new AtomicInteger();
    ofc.override(r ->
        r.line().equals("POST /v1/definitions") && posts.incrementAndGet() == 2
            ? OfcStandIn.problem(503, "GATEWAY_JWKS_UNAVAILABLE", Map.of("Retry-After", "1"))
            : null);

    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).as(run.output()).isZero();
    assertThat(run.stderr())
        .contains("503 GATEWAY_JWKS_UNAVAILABLE")
        .contains("the publication runs again in 1 s");
    // The whole publication again: look-ups, token check, the remaining uploads
    assertThat(lines("GET", "/v1/artifacts")).hasSize(8);
    assertThat(lines("GET", "/v1/publisher")).hasSize(2);
    assertThat(lines("POST", "/v1/definitions")).hasSize(5);
    assertThat(run.stdout()).contains("**Result:** published: 4 stored, 0 already held");
    for (Definition d : release.definitions()) {
      assertThat(ofc.digests(d.id())).containsExactly(d.sha256());
    }
  }

  @Test
  void givesUpWhenTheRetryWindowHasPassed() {
    ofc.override(r ->
        r.line().equals("GET /v1/publisher")
            ? OfcStandIn.problem(503, "GATEWAY_JWKS_UNAVAILABLE", Map.of("Retry-After", "1"))
            : null);

    Run run = Publisher.run(work, release, ofc.baseUrl(), OfcStandIn.TOKEN, ofc.caPem(), 3);

    assertThat(run.code()).isEqualTo(1);
    assertThat(run.stderr())
        .containsPattern("gave up after \\d+ s \\(retry window 3 s\\)")
        .contains("last failure: token check (GET v1/publisher): 503 GATEWAY_JWKS_UNAVAILABLE");
    assertThat(lines("GET", "/v1/publisher").size()).isBetween(2, 4);
    assertThat(lines("POST", "/v1/definitions")).isEmpty();
  }

  @Test
  void conflictAfterTheLookUpIsNotRetried() {
    AtomicInteger posts = new AtomicInteger();
    ofc.override(r ->
        r.line().equals("POST /v1/definitions") && posts.incrementAndGet() == 2
            ? OfcStandIn.problem(409, "VERSION_TAKEN", Map.of())
            : null);

    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).isEqualTo(1);
    assertThat(lines("POST", "/v1/definitions")).hasSize(2);
    assertThat(lines("GET", "/v1/artifacts")).hasSize(4);
    Definition second = release.definitions().get(1);
    assertThat(run.stdout())
        .contains("failed: upload of " + second.id() + ": 409 VERSION_TAKEN")
        .contains("| `" + release.definitions().get(0).id() + "` | 1.0 | `")
        .contains("| stored |")
        .contains("| not sent |");
  }

  @Test
  void unprocessableReportsTheViolations() {
    ofc.override(r ->
        r.line().equals("POST /v1/definitions")
            ? OfcStandIn.problem(
                422,
                "INVALID_DEFINITION",
                Map.of(),
                List.of(
                    new String[] {"SCHEMA_VIOLATION", "/parameterSchema/properties"},
                    new String[] {"INVALID_ENUM_VALUE", "/kind"}))
            : null);

    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).isEqualTo(1);
    assertThat(lines("POST", "/v1/definitions")).hasSize(1);
    assertThat(run.stderr())
        .contains("422 INVALID_DEFINITION")
        .contains("SCHEMA_VIOLATION at '/parameterSchema/properties'")
        .contains("INVALID_ENUM_VALUE at '/kind'");
  }

  @Test
  void digestMismatchWithSha256SumsSendsNothing() throws IOException {
    Definition changed = release.definitions().get(3);
    Path file = release.dir().resolve(changed.file());
    Files.writeString(file, Files.readString(file, UTF_8) + " ", UTF_8);

    Run run = publish(OfcStandIn.TOKEN);

    assertThat(run.code()).isEqualTo(1);
    assertThat(ofc.requests()).isEmpty();
    assertThat(run.stderr())
        .contains(changed.file() + ": SHA-256")
        .contains("does not match SHA256SUMS");
  }

  @Test
  void baseUrlThatIsNotHttpsSendsNothing() throws IOException {
    List<String> received = new ArrayList<>();
    HttpServer plain =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    plain.createContext(
        "/",
        exchange -> {
          synchronized (received) {
            received.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
          }
          exchange.sendResponseHeaders(500, -1);
          exchange.close();
        });
    plain.start();
    try {
      String url = "http://localhost:" + plain.getAddress().getPort() + "/ofc/";

      Run run = Publisher.run(work, release, url, OfcStandIn.TOKEN, ofc.caPem(), 600);

      assertThat(run.code()).isEqualTo(1);
      assertThat(run.stderr()).contains("OFC_BASE_URL must be an https:// URL; nothing was sent");
      synchronized (received) {
        assertThat(received).isEmpty();
      }
    } finally {
      plain.stop(0);
    }
    assertThat(ofc.requests()).isEmpty();
  }

  @Test
  void theStandInsAnswersAreCheckedAgainstTheContract() throws IOException {
    // A broken answer (a page item without its required members) is caught: the contract check
    // is not vacuous
    ofc.override(r ->
        r.line().equals("GET /v1/artifacts")
            ? new Answer(
                200,
                Map.of("Content-Type", "application/json"),
                "{\"items\":[{\"id\":\"x\"}]}".getBytes(UTF_8))
            : null);

    publish(OfcStandIn.TOKEN);

    List<String> violations = ofc.violations();
    ofc.override(r -> null);
    assertThat(violations).isNotEmpty().allMatch(v -> v.startsWith("GET /v1/artifacts → 200"));
    // Do not fail @AfterEach on the deliberately broken answers
    ofc.close();
    ofc = new OfcStandIn(Files.createDirectories(dir.resolve("tls-2")), contract);
  }
}
