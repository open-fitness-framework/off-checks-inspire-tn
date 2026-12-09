package org.openfitnessframework.off.checks.inspire.tn.ofc;

import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.openfitnessframework.off.checks.inspire.tn.e2e.TestHttps;

/**
 * HTTPS in front of the OFC test environment, which serves plain HTTP (PROJ-13 AC-11): the
 * publisher accepts only {@code https://} base URLs, so the test does not loosen that rule but
 * forwards HTTPS (a CA generated at test time) to the OFC on loopback. It records what the
 * publisher sent, which proves "nothing sent" and "the look-ups carry no token".
 */
final class OfcHttpsFront implements AutoCloseable {

  /**
   * One forwarded request.
   *
   * @param method the method
   * @param path the path
   * @param authorized whether it carried an {@code Authorization} header
   */
  record Forwarded(String method, String path, boolean authorized) {

    /**
     * The method and path.
     *
     * @return e.g. {@code POST /v1/definitions}
     */
    String line() {
      return method + " " + path;
    }
  }

  private static final Set<String> REQUEST_HEADERS =
      Set.of("accept", "authorization", "content-type", "content-digest");
  private static final Set<String> HOP_BY_HOP =
      Set.of("connection", "content-length", "transfer-encoding", "keep-alive", "date");

  private final HttpClient http =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(5))
          .followRedirects(HttpClient.Redirect.NEVER)
          .build();
  private final String target;
  private final TestHttps server;
  private final List<Forwarded> forwarded = new ArrayList<>();

  /**
   * Starts the front.
   *
   * @param dir an empty folder for the certificates
   * @param port the OFC's plain HTTP port on loopback
   */
  OfcHttpsFront(Path dir, int port) {
    this.target = "http://127.0.0.1:" + port;
    this.server = TestHttps.handling(dir, this::forward);
  }

  /**
   * The base URL ({@code OFC_BASE_URL}).
   *
   * @return the URL
   */
  String baseUrl() {
    return server.url("/");
  }

  /**
   * The CA certificate.
   *
   * @return the PEM file
   */
  Path caPem() {
    return server.caPem();
  }

  /**
   * The requests forwarded so far.
   *
   * @return a copy
   */
  synchronized List<Forwarded> forwarded() {
    return List.copyOf(forwarded);
  }

  /** Forgets the recorded requests. */
  synchronized void clear() {
    forwarded.clear();
  }

  private void forward(HttpExchange exchange) throws IOException {
    try (exchange) {
      byte[] body = exchange.getRequestBody().readAllBytes();
      URI uri = exchange.getRequestURI();
      synchronized (this) {
        forwarded.add(
            new Forwarded(
                exchange.getRequestMethod(),
                uri.getPath(),
                exchange.getRequestHeaders().containsKey("Authorization")));
      }
      HttpRequest.Builder request =
          HttpRequest.newBuilder(
                  URI.create(
                      target
                          + uri.getRawPath()
                          + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())))
              .timeout(Duration.ofSeconds(30))
              .method(
                  exchange.getRequestMethod(),
                  body.length == 0
                      ? HttpRequest.BodyPublishers.noBody()
                      : HttpRequest.BodyPublishers.ofByteArray(body));
      exchange
          .getRequestHeaders()
          .forEach((name, values) -> {
            if (REQUEST_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
              values.forEach(v -> request.header(name, v));
            }
          });
      HttpResponse<byte[]> response;
      try {
        response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      } catch (IOException e) {
        exchange.sendResponseHeaders(502, -1);
        return;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        exchange.sendResponseHeaders(502, -1);
        return;
      }
      response
          .headers()
          .map()
          .forEach((name, values) -> {
            if (!name.startsWith(":") && !HOP_BY_HOP.contains(name.toLowerCase(Locale.ROOT))) {
              values.forEach(v -> exchange.getResponseHeaders().add(name, v));
            }
          });
      byte[] answer = response.body();
      exchange.sendResponseHeaders(response.statusCode(), answer.length == 0 ? -1 : answer.length);
      if (answer.length > 0) {
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(answer);
        }
      }
    }
  }

  @Override
  public void close() {
    server.close();
  }
}
