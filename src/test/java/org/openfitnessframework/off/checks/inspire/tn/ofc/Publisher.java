package org.openfitnessframework.off.checks.inspire.tn.ofc;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the publisher ({@code scripts/release/ofc_publish.py publish}) as the workflow "Publish to
 * the OFC" does, as a separate process, and builds the release files it reads (PROJ-13). The
 * attestation check of the real run ({@code gh attestation verify}) is stood in for by a stub that
 * accepts every file; the Python tests cover the real call and its refusal.
 */
final class Publisher {

  /** The publisher script. */
  static final Path SCRIPT = Path.of("scripts", "release", "ofc_publish.py");

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final AtomicInteger RUNS = new AtomicInteger();

  private Publisher() {}

  /**
   * One definition of the release files.
   *
   * @param file the file name
   * @param id the definition's id
   * @param version its version
   * @param sha256 the SHA-256 of its bytes
   * @param bytes the bytes
   */
  @SuppressWarnings("ArrayRecordComponent") // bytes of a test document, never compared as records
  record Definition(String file, String id, String version, String sha256, byte[] bytes) {}

  /**
   * The release files of a test: the definitions, an SBOM (JSON, never sent) and {@code
   * SHA256SUMS}.
   *
   * @param dir the folder
   * @param definitions the definitions, sorted by id
   */
  record Release(Path dir, List<Definition> definitions) {

    /**
     * The definition of an id.
     *
     * @param id the id
     * @return the definition
     */
    Definition definition(String id) {
      return definitions.stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
    }
  }

  /**
   * The result of a run.
   *
   * @param code the exit code
   * @param stdout standard output (the summary)
   * @param stderr standard error (the log)
   */
  record Run(int code, String stdout, String stderr) {

    /**
     * Everything the run printed.
     *
     * @return standard output and error
     */
    String output() {
      return stdout + "\n" + stderr;
    }
  }

  /**
   * Release files from the definition documents of the source tree.
   *
   * @param dir an empty folder
   * @return the release
   */
  static Release fromSources(Path dir) {
    Map<String, byte[]> files = new TreeMap<>();
    try (Stream<Path> paths = Files.list(Path.of("src", "main", "resources", "definitions"))) {
      for (Path p : paths.toList()) {
        files.put(p.getFileName().toString(), Files.readAllBytes(p));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return release(dir, files);
  }

  /**
   * Release files from the definition documents of the packaged plug-in JAR, as the release
   * attaches them (PROJ-12).
   *
   * @param dir an empty folder
   * @param jar the plug-in JAR
   * @return the release
   */
  static Release fromJar(Path dir, Path jar) {
    Map<String, byte[]> files = new TreeMap<>();
    try (ZipFile zip = new ZipFile(jar.toFile())) {
      for (ZipEntry entry : zip.stream().toList()) {
        String name = entry.getName();
        if (name.startsWith("definitions/") && name.endsWith(".json")) {
          try (InputStream in = zip.getInputStream(entry)) {
            files.put(name.substring("definitions/".length()), in.readAllBytes());
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return release(dir, files);
  }

  private static Release release(Path dir, Map<String, byte[]> definitionFiles) {
    try {
      Map<String, byte[]> all = new TreeMap<>(definitionFiles);
      all.put(
          "off-checks-inspire-tn-0.0.0-cyclonedx.json",
          "{\"bomFormat\":\"CycloneDX\",\"specVersion\":\"1.6\"}\n".getBytes(UTF_8));
      StringBuilder sums = new StringBuilder();
      for (Map.Entry<String, byte[]> e : all.entrySet()) {
        Files.write(dir.resolve(e.getKey()), e.getValue());
        sums.append(OfcStandIn.sha256(e.getValue())).append("  ").append(e.getKey()).append('\n');
      }
      Files.writeString(dir.resolve("SHA256SUMS"), sums.toString(), UTF_8);
      List<Definition> definitions = new ArrayList<>();
      for (Map.Entry<String, byte[]> e : definitionFiles.entrySet()) {
        JsonNode node = JSON.readTree(e.getValue());
        definitions.add(
            new Definition(
                e.getKey(),
                node.path("id").asString(),
                node.path("version").asString(),
                OfcStandIn.sha256(e.getValue()),
                e.getValue()));
      }
      definitions.sort((a, b) -> a.id().compareTo(b.id()));
      return new Release(dir, List.copyOf(definitions));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Runs the publisher.
   *
   * @param work a folder for the stub, the logs and the summary
   * @param release the release files
   * @param baseUrl {@code OFC_BASE_URL}
   * @param token {@code OFC_PUBLISHER_TOKEN}, or {@code null} for none
   * @param caPem the CA to trust ({@code SSL_CERT_FILE})
   * @param retryWindow the retry window in seconds (600 in a real run)
   * @return the result
   */
  static Run run(
      Path work,
      Release release,
      String baseUrl,
      @Nullable String token,
      Path caPem,
      int retryWindow) {
    try {
      int n = RUNS.incrementAndGet();
      Path gh = work.resolve("gh-stub");
      if (!Files.exists(gh)) {
        Files.writeString(gh, "#!/bin/sh\n# accepts every attestation (test stand-in)\nexit 0\n");
        Files.setPosixFilePermissions(gh, PosixFilePermissions.fromString("rwx------"));
      }
      Path out = work.resolve("publisher-" + n + ".out");
      Path err = work.resolve("publisher-" + n + ".err");
      ProcessBuilder builder =
          new ProcessBuilder(
                  "python3",
                  SCRIPT.toAbsolutePath().toString(),
                  "publish",
                  "--files",
                  release.dir().toString(),
                  "--version",
                  "0.0.0",
                  "--gh",
                  gh.toString(),
                  "--retry-window",
                  Integer.toString(retryWindow))
              .redirectOutput(out.toFile())
              .redirectError(err.toFile());
      Map<String, String> environment = builder.environment();
      environment.remove("GITHUB_ACTIONS");
      environment.remove("GITHUB_STEP_SUMMARY");
      environment.remove("OFC_PUBLISHER_TOKEN");
      environment.put("OFC_BASE_URL", baseUrl);
      if (token != null) {
        environment.put("OFC_PUBLISHER_TOKEN", token);
      }
      environment.put("SSL_CERT_FILE", caPem.toString());
      environment.put("PYTHONDONTWRITEBYTECODE", "1");
      Process process = builder.start();
      if (!process.waitFor(retryWindow + 120L, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new AssertionError("the publisher did not finish in time");
      }
      return new Run(
          process.exitValue(), Files.readString(out, UTF_8), Files.readString(err, UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
