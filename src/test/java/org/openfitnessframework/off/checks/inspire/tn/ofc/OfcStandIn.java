package org.openfitnessframework.off.checks.inspire.tn.ofc;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.e2e.TestHttps;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A stand-in OFC over HTTPS (a CA generated at test time) for the publisher's tests in every {@code
 * verify} (PROJ-13 AC-12). It holds definitions in memory, answers the look-up, the token check and
 * the upload like OFC 0.1.1, records every request, and checks every request and every answer
 * against the pinned {@code openapi.yaml} ({@link OpenApiContract}); a test fails on any {@link
 * #violations()}. A test may replace answers with {@link #override}.
 */
final class OfcStandIn implements AutoCloseable {

  /** The base path the stand-in serves under: a base URL with a path, as behind a gateway. */
  static final String BASE_PATH = "/ofc/";

  /** The token with the publisher role. */
  static final String TOKEN = "stand-in-token-with-role";

  /** A valid token without the publisher role. */
  static final String NO_ROLE_TOKEN = "stand-in-token-without-role";

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Pattern DIGEST = Pattern.compile("(?:^|,)\\s*sha-256=:([^:]*):");

  /**
   * One request as received.
   *
   * @param method the method
   * @param path the path without the base path, starting with {@code /}
   * @param query the decoded query parameters
   * @param headers the headers, names in lower case
   * @param body the body
   */
  @SuppressWarnings("ArrayRecordComponent") // bytes of a test document, never compared as records
  record Request(
      String method,
      String path,
      Map<String, List<String>> query,
      Map<String, String> headers,
      byte[] body) {

    /**
     * Whether the request carried an {@code Authorization} header.
     *
     * @return true if it did
     */
    boolean authorized() {
      return headers.containsKey("authorization");
    }

    /**
     * The method and path, e.g. {@code POST /v1/definitions}.
     *
     * @return the text
     */
    String line() {
      return method + " " + path;
    }
  }

  /**
   * An answer.
   *
   * @param status the status
   * @param headers the headers
   * @param body the body
   */
  @SuppressWarnings("ArrayRecordComponent") // bytes of a test document, never compared as records
  record Answer(int status, Map<String, String> headers, byte[] body) {}

  private record Held(String digest, String version, int size, String name, String kind) {}

  private final OpenApiContract contract;
  private final TestHttps server;
  private final Map<String, List<Held>> held = new LinkedHashMap<>();
  private final List<Request> requests = new ArrayList<>();
  private final List<String> violations = new ArrayList<>();
  private Function<Request, @Nullable Answer> override = r -> null;
  private int pageSize = 1000;

  /**
   * Starts the stand-in.
   *
   * @param dir an empty folder for the certificates
   * @param contract the contract to check against
   */
  OfcStandIn(Path dir, OpenApiContract contract) {
    this.contract = contract;
    this.server = TestHttps.handling(dir, this::handle);
  }

  /**
   * The base URL ({@code OFC_BASE_URL}).
   *
   * @return the URL, ending with {@code /}
   */
  String baseUrl() {
    return server.url(BASE_PATH);
  }

  /**
   * The CA certificate of the stand-in's TLS certificate.
   *
   * @return the PEM file
   */
  Path caPem() {
    return server.caPem();
  }

  /**
   * Lets the stand-in hold a document under an id, as if published before.
   *
   * @param id the id
   * @param document the bytes
   */
  synchronized void hold(String id, byte[] document) {
    JsonNode node = parse(document);
    hold(
        id,
        new Held(
            sha256(document),
            node == null ? "1.0" : node.path("version").asString("1.0"),
            document.length,
            node == null ? "x" : node.path("name").asString("x"),
            node == null ? "test" : node.path("kind").asString("test")));
  }

  private void hold(String id, Held entry) {
    held.computeIfAbsent(id, k -> new ArrayList<>()).add(entry);
  }

  /**
   * Replaces answers: the function sees every request first; a non-null answer is sent instead of
   * the stand-in's own (and checked against the contract all the same).
   *
   * @param function the override
   */
  synchronized void override(Function<Request, @Nullable Answer> function) {
    this.override = function;
  }

  /**
   * The page size of the look-up (to test paging).
   *
   * @param size refs per page
   */
  synchronized void pageSize(int size) {
    this.pageSize = size;
  }

  /**
   * The requests received so far.
   *
   * @return a copy
   */
  synchronized List<Request> requests() {
    return List.copyOf(requests);
  }

  /** Forgets the recorded requests. */
  synchronized void clearRequests() {
    requests.clear();
  }

  /**
   * Requests and answers that broke the contract.
   *
   * @return a copy
   */
  synchronized List<String> violations() {
    return List.copyOf(violations);
  }

  /**
   * The digests held under an id.
   *
   * @param id the id
   * @return the digests, oldest first
   */
  synchronized List<String> digests(String id) {
    return held.getOrDefault(id, List.of()).stream().map(Held::digest).toList();
  }

  private void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      byte[] body = exchange.getRequestBody().readAllBytes();
      String rawPath = exchange.getRequestURI().getRawPath();
      Map<String, String> headers = new LinkedHashMap<>();
      exchange
          .getRequestHeaders()
          .forEach((k, v) -> headers.put(k.toLowerCase(Locale.ROOT), String.join(",", v)));
      Answer answer;
      synchronized (this) {
        if (!rawPath.startsWith(BASE_PATH)) {
          violations.add(exchange.getRequestMethod() + " " + rawPath + ": outside the base URL");
          answer = new Answer(404, Map.of(), new byte[0]);
        } else {
          String path = "/" + URLDecoder.decode(rawPath.substring(BASE_PATH.length()), UTF_8);
          Request request =
              new Request(
                  exchange.getRequestMethod(),
                  path,
                  query(exchange.getRequestURI().getRawQuery()),
                  headers,
                  body);
          requests.add(request);
          violations.addAll(
              contract.checkRequest(
                  request.method(), path, request.query(), request.headers(), body));
          Answer replaced = override.apply(request);
          answer = replaced != null ? replaced : answer(request);
          violations.addAll(
              contract.checkResponse(
                  request.method(), path, answer.status(), lower(answer.headers()), answer.body()));
        }
      }
      answer.headers().forEach((k, v) -> exchange.getResponseHeaders().set(k, v));
      exchange.sendResponseHeaders(
          answer.status(), answer.body().length == 0 ? -1 : answer.body().length);
      if (answer.body().length > 0) {
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(answer.body());
        }
      }
    }
  }

  private Answer answer(Request request) {
    return switch (request.line()) {
      case "GET /v1/artifacts" -> lookUp(request);
      case "GET /v1/publisher" -> publisher(request);
      case "POST /v1/definitions" -> publish(request);
      default -> problem(500, "INTERNAL_ERROR", Map.of());
    };
  }

  private Answer lookUp(Request request) {
    String id = request.query().getOrDefault("id", List.of("")).get(0);
    List<Held> refs = held.getOrDefault(id, List.of());
    int from = Integer.parseInt(request.query().getOrDefault("cursor", List.of("0")).get(0));
    int to = Math.min(refs.size(), from + pageSize);
    ObjectNode page = JSON.createObjectNode();
    ArrayNode items = page.putArray("items");
    for (Held ref : refs.subList(from, to)) {
      ObjectNode item = items.addObject();
      item.put("id", id);
      ObjectNode digest = item.putObject("digest");
      digest.put("algorithm", "sha-256");
      digest.put("value", ref.digest());
      item.put("mediaType", "application/json");
      item.put("size", ref.size());
      item.put("artifactType", "definition");
      item.put("storedAt", "2026-12-09T09:00:00Z");
      item.put("href", "/artifacts/sha256/" + ref.digest());
      item.put("version", ref.version());
    }
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Content-Type", "application/json");
    if (to < refs.size()) {
      String next =
          "/v1/artifacts?id="
              + URLEncoder.encode(id, UTF_8)
              + "&limit="
              + pageSize
              + "&cursor="
              + to;
      page.put("next", next);
      headers.put("Link", "<" + next + ">; rel=\"next\"");
    }
    return new Answer(200, headers, JSON.writeValueAsBytes(page));
  }

  private Answer publisher(Request request) {
    String authorization = request.headers().getOrDefault("authorization", "");
    boolean role = authorization.equals("Bearer " + TOKEN);
    if (!role && !authorization.equals("Bearer " + NO_ROLE_TOKEN)) {
      return problem(401, "AUTHENTICATION_FAILED", Map.of("WWW-Authenticate", "Bearer"));
    }
    ObjectNode body = JSON.createObjectNode();
    body.put("sub", role ? "off-project" : "someone");
    body.put("publisher", role);
    return new Answer(
        200,
        Map.of("Content-Type", "application/json", "Cache-Control", "no-store"),
        JSON.writeValueAsBytes(body));
  }

  private Answer publish(Request request) {
    String authorization = request.headers().getOrDefault("authorization", "");
    if (authorization.equals("Bearer " + NO_ROLE_TOKEN)) {
      return problem(403, "PUBLISHER_ROLE_REQUIRED", Map.of());
    }
    if (!authorization.equals("Bearer " + TOKEN)) {
      return problem(401, "AUTHENTICATION_FAILED", Map.of("WWW-Authenticate", "Bearer"));
    }
    String digest = sha256(request.body());
    Matcher m = DIGEST.matcher(request.headers().getOrDefault("content-digest", ""));
    if (!m.find()
        || !HexFormat.of().formatHex(Base64.getDecoder().decode(m.group(1))).equals(digest)) {
      return problem(422, "DIGEST_MISMATCH", Map.of());
    }
    JsonNode document = parse(request.body());
    if (document == null || !document.path("id").isString()) {
      return problem(422, "INVALID_DEFINITION", Map.of());
    }
    String id = document.path("id").asString();
    List<Held> refs = held.getOrDefault(id, List.of());
    if (refs.stream().anyMatch(h -> h.digest().equals(digest))) {
      return metadata(
          200, id, refs.stream().filter(h -> h.digest().equals(digest)).findFirst().get());
    }
    if (!refs.isEmpty()) {
      return problem(409, "VERSION_TAKEN", Map.of());
    }
    Held entry =
        new Held(
            digest,
            document.path("version").asString(),
            request.body().length,
            document.path("name").asString(),
            document.path("kind").asString());
    hold(id, entry);
    return metadata(201, id, entry);
  }

  private static Answer metadata(int status, String id, Held entry) {
    ObjectNode body = JSON.createObjectNode();
    ObjectNode digest = body.putObject("digest");
    digest.put("algorithm", "sha-256");
    digest.put("value", entry.digest());
    body.put("size", entry.size());
    body.put("mediaType", "application/json");
    body.put("artifactType", "definition");
    body.put("storedAt", "2026-12-09T09:00:00Z");
    body.putArray("ids").add(id);
    body.put("idsTruncated", false);
    body.put("href", "/artifacts/sha256/" + entry.digest());
    ObjectNode definition = body.putObject("definition");
    definition.put("id", id);
    definition.put("version", entry.version());
    definition.put("name", entry.name());
    definition.put("kind", entry.kind());
    return new Answer(
        status,
        Map.of(
            "Content-Type",
            "application/json",
            "Location",
            "/v1/artifacts/sha256/" + entry.digest(),
            "Cache-Control",
            "no-store"),
        JSON.writeValueAsBytes(body));
  }

  /**
   * A problem answer of the OFC (RFC 9457 with a stable code).
   *
   * @param status the status
   * @param code the code
   * @param headers further headers
   * @return the answer
   */
  static Answer problem(int status, String code, Map<String, String> headers) {
    return problem(status, code, headers, null);
  }

  /**
   * A problem answer with off-core violations.
   *
   * @param status the status
   * @param code the code
   * @param headers further headers
   * @param violations code and pointer of each violation, or {@code null}
   * @return the answer
   */
  static Answer problem(
      int status, String code, Map<String, String> headers, @Nullable List<String[]> violations) {
    ObjectNode body = JSON.createObjectNode();
    body.put("type", "about:blank");
    body.put("title", code);
    body.put("status", status);
    body.put("code", code);
    if (violations != null) {
      ArrayNode list = body.putArray("violations");
      for (String[] v : violations) {
        ObjectNode entry = list.addObject();
        entry.put("code", v[0]);
        entry.put("pointer", v[1]);
        entry.put("message", "stand-in violation");
      }
    }
    Map<String, String> all = new LinkedHashMap<>(headers);
    all.put("Content-Type", "application/problem+json");
    all.put("Cache-Control", "no-store");
    return new Answer(status, all, JSON.writeValueAsBytes(body));
  }

  private static Map<String, List<String>> query(@Nullable String raw) {
    Map<String, List<String>> query = new LinkedHashMap<>();
    if (raw == null || raw.isEmpty()) {
      return query;
    }
    for (String pair : raw.split("&", -1)) {
      int eq = pair.indexOf('=');
      String name = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), UTF_8);
      String value = eq < 0 ? "" : decodeQueryValue(pair.substring(eq + 1));
      query.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
    }
    return query;
  }

  /** As the OFC decodes a query value: percent-decoding, {@code +} stays a plus sign. */
  private static String decodeQueryValue(String raw) {
    return URLDecoder.decode(raw.replace("+", "%2B"), UTF_8);
  }

  private static Map<String, String> lower(Map<String, String> headers) {
    Map<String, String> lower = new LinkedHashMap<>();
    headers.forEach((k, v) -> lower.put(k.toLowerCase(Locale.ROOT), v));
    return lower;
  }

  private static @Nullable JsonNode parse(byte[] document) {
    try {
      JsonNode node = JSON.readTree(document);
      return node.isObject() ? node : null;
    } catch (JacksonException e) {
      return null;
    }
  }

  /**
   * The SHA-256 of bytes, lower-case hex.
   *
   * @param bytes the bytes
   * @return the digest
   */
  static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void close() {
    server.close();
  }
}
