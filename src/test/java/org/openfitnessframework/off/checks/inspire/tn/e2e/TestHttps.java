package org.openfitnessframework.off.checks.inspire.tn.e2e;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * An HTTPS server on the host's loopback that serves fixtures to the OFE's downloader (off-engine
 * PROJ-12: orders name their data by https URL). Its CA and server certificate ({@code localhost})
 * are generated at test time with the JDK's {@code keytool} in a temporary folder, with a random
 * store password; the CA certificate is handed to the OFE as {@code OFE_DOWNLOAD_CA_FILE}. Nothing
 * of it is committed.
 */
public final class TestHttps implements AutoCloseable {

  /** Requests served at once; the OFE downloads up to four files at a time. */
  private static final int THREADS = 8;

  private final Path caPem;
  private final HttpsServer server;
  private final ExecutorService executor;

  /**
   * Generates the certificates and serves the files, each held in memory (small fixtures).
   *
   * @param dir an empty temporary folder
   * @param files the URL path (starting with {@code /}) and file of each served file
   */
  TestHttps(Path dir, Map<String, Path> files) {
    this(dir, server -> inMemory(server, files));
  }

  /**
   * Generates the certificates and serves every file below a directory, streamed from disk
   * (PROJ-15: the design target's 5 GB do not fit in memory). A file {@code a/b.gml} below the root
   * is served at {@code <prefix>/a/b.gml}.
   *
   * @param dir an empty temporary folder for the certificates
   * @param prefix the URL path prefix, starting with {@code /} and not ending with one
   * @param root the directory whose files are served
   * @return the started server
   */
  public static TestHttps directory(Path dir, String prefix, Path root) {
    return new TestHttps(dir, server -> streamed(server, prefix, root));
  }

  /**
   * Generates the certificates and serves every request with one handler (PROJ-13: the stand-in OFC
   * and the HTTPS front of the real OFC).
   *
   * @param dir an empty temporary folder for the certificates
   * @param handler the handler of every path
   * @return the started server
   */
  public static TestHttps handling(Path dir, HttpHandler handler) {
    return new TestHttps(dir, server -> server.createContext("/", handler));
  }

  private TestHttps(Path dir, java.util.function.Consumer<HttpsServer> contexts) {
    try {
      String password = HexFormat.of().formatHex(new SecureRandom().generateSeed(16));
      Path ca = dir.resolve("ca.p12");
      Path store = dir.resolve("server.p12");
      caPem = dir.resolve("ca.pem");
      Path csr = dir.resolve("server.csr");
      Path cert = dir.resolve("server.pem");
      keytool(
          dir,
          "-genkeypair",
          "-alias",
          "ca",
          "-keyalg",
          "EC",
          "-groupname",
          "secp256r1",
          "-dname",
          "CN=off-checks-inspire-tn e2e test CA",
          "-ext",
          "bc:c",
          // Key usage on the CA: strict X.509 verification (Python 3.13+, OpenSSL's x509_strict,
          // used by the OFC publisher's tests, PROJ-13) refuses a CA certificate without it
          "-ext",
          "ku:c=keyCertSign,cRLSign",
          "-validity",
          "2",
          "-keystore",
          ca.toString(),
          "-storetype",
          "PKCS12",
          "-storepass",
          password);
      keytool(
          dir,
          "-exportcert",
          "-rfc",
          "-alias",
          "ca",
          "-keystore",
          ca.toString(),
          "-storepass",
          password,
          "-file",
          caPem.toString());
      keytool(
          dir,
          "-genkeypair",
          "-alias",
          "server",
          "-keyalg",
          "EC",
          "-groupname",
          "secp256r1",
          "-dname",
          "CN=localhost",
          "-validity",
          "2",
          "-keystore",
          store.toString(),
          "-storetype",
          "PKCS12",
          "-storepass",
          password);
      keytool(
          dir,
          "-certreq",
          "-alias",
          "server",
          "-keystore",
          store.toString(),
          "-storepass",
          password,
          "-file",
          csr.toString());
      keytool(
          dir,
          "-gencert",
          "-rfc",
          "-alias",
          "ca",
          "-keystore",
          ca.toString(),
          "-storepass",
          password,
          "-infile",
          csr.toString(),
          "-outfile",
          cert.toString(),
          "-ext",
          "san=dns:localhost",
          "-ext",
          "eku=serverAuth",
          "-validity",
          "2");
      keytool(
          dir,
          "-importcert",
          "-noprompt",
          "-alias",
          "ca",
          "-keystore",
          store.toString(),
          "-storepass",
          password,
          "-file",
          caPem.toString());
      keytool(
          dir,
          "-importcert",
          "-alias",
          "server",
          "-keystore",
          store.toString(),
          "-storepass",
          password,
          "-file",
          cert.toString());
      // The OFE in its container (another user) reads the CA certificate through a bind mount
      Files.setPosixFilePermissions(caPem, PosixFilePermissions.fromString("rw-r--r--"));

      KeyStore keys = KeyStore.getInstance("PKCS12");
      try (InputStream in = Files.newInputStream(store)) {
        keys.load(in, password.toCharArray());
      }
      KeyManagerFactory kmf =
          KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
      kmf.init(keys, password.toCharArray());
      SSLContext tls = SSLContext.getInstance("TLS");
      tls.init(kmf.getKeyManagers(), null, null);

      server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.setHttpsConfigurator(new HttpsConfigurator(tls));
      executor = Executors.newFixedThreadPool(THREADS);
      server.setExecutor(executor);
      contexts.accept(server);
      server.start();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void inMemory(HttpsServer server, Map<String, Path> files) {
    for (Map.Entry<String, Path> e : files.entrySet()) {
      byte[] bytes;
      try {
        bytes = Files.readAllBytes(e.getValue());
      } catch (IOException x) {
        throw new UncheckedIOException(x);
      }
      server.createContext(
          e.getKey(),
          exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/gml+xml");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(bytes);
            }
          });
    }
  }

  private static void streamed(HttpsServer server, String prefix, Path root) {
    Path base = root.toAbsolutePath().normalize();
    server.createContext(
        prefix + "/",
        exchange -> {
          try (exchange) {
            String relative = exchange.getRequestURI().getPath().substring(prefix.length() + 1);
            Path file = base.resolve(relative).normalize();
            if (!exchange.getRequestMethod().equals("GET")
                || relative.isEmpty()
                || !file.startsWith(base)
                || !Files.isRegularFile(file)) {
              exchange.sendResponseHeaders(404, -1);
              return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/gml+xml");
            exchange.sendResponseHeaders(200, Files.size(file));
            try (OutputStream out = exchange.getResponseBody()) {
              Files.copy(file, out);
            }
          }
        });
  }

  private static void keytool(Path dir, String... args) throws IOException {
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
    command.addAll(List.of(args));
    Path log = Files.createTempFile(dir, "keytool", ".log");
    Process process =
        new ProcessBuilder(command)
            .directory(dir.toFile())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
    try {
      if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
        process.destroyForcibly();
        throw new AssertionError("keytool " + args[0] + " failed: " + Files.readString(log));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /**
   * The CA certificate (PEM).
   *
   * @return the file
   */
  public Path caPem() {
    return caPem;
  }

  /**
   * The https URL of a served path, with the host name {@code localhost}.
   *
   * @param path the path
   * @return the URL
   */
  public String url(String path) {
    return "https://localhost:" + server.getAddress().getPort() + path;
  }

  @Override
  public void close() {
    server.stop(0);
    executor.shutdownNow();
  }
}
