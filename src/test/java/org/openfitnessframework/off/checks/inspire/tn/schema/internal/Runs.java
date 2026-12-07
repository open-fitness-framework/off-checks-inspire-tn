package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.schema.XmlSchemaConformityCheck;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionDefinition;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * Runs the check directly through a {@link CheckContext}, without the engine: the unit tests' way
 * to reach every branch quickly. The engine harness tests ({@code *IT}) run the packaged JAR.
 */
final class Runs {

  /** The vendored TN Road bundle in {@code artifacts/}. */
  static final Path TN_BUNDLE = Path.of("artifacts", "inspire-tn-ro-4.0-schemas-2026-12-07.zip");

  static final String TN_RO =
      "https://inspire.ec.europa.eu/schemas/tn-ro/4.0/RoadTransportNetwork.xsd";
  static final String WFS = "http://schemas.opengis.net/wfs/2.0/wfs.xsd";
  static final String BUNDLE_ID = "https://example.org/artifacts/test-schemas";

  private static final AtomicInteger RUNS = new AtomicInteger();

  private Runs() {}

  static byte[] tnBundle() {
    try {
      return Files.readAllBytes(TN_BUNDLE);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static AssertionDefinition definition() {
    try (InputStream in =
        Objects.requireNonNull(
            new XmlSchemaConformityCheck().openDefinition(XmlSchemaConformityCheck.DEFINITION))) {
      return AssertionDefinition.read(in.readAllBytes()).value();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static JsonObject json(String text) {
    Validation<JsonValue> v = OffJson.parse(text.getBytes(StandardCharsets.UTF_8));
    if (!v.isValid() || !(v.value() instanceof JsonObject o)) {
      throw new IllegalArgumentException("not a JSON object: " + v.violations());
    }
    return o;
  }

  static String refJson(String id, byte[] bytes) {
    return "{\"id\":\""
        + id
        + "\",\"digest\":{\"algorithm\":\"sha-256\",\"value\":\""
        + Digests.sha256(bytes).value()
        + "\"}}";
  }

  static String parameters(byte[] bundle, String... entrySchemas) {
    StringBuilder sb = new StringBuilder("{\"schema\":").append(refJson(BUNDLE_ID, bundle));
    sb.append(",\"entrySchemas\":[");
    for (int i = 0; i < entrySchemas.length; i++) {
      sb.append(i == 0 ? "" : ",").append('"').append(entrySchemas[i]).append('"');
    }
    return sb.append("]}").toString();
  }

  /**
   * The outcome of one direct run.
   *
   * @param result the check result
   * @param evidence the evidence text
   */
  record Run(CheckResult result, String evidence) {

    CheckResult.Test test() {
      return (CheckResult.Test) result;
    }

    JsonObject json() {
      return Runs.json(evidence);
    }

    /** A number member of {@code counts}. */
    long count(String name) {
      return number(member(json(), "counts", name));
    }

    /** The groups of the evidence. */
    List<JsonObject> groups() {
      List<JsonObject> groups = new ArrayList<>();
      for (JsonValue v : ((JsonArray) member(json(), "groups")).elements()) {
        groups.add((JsonObject) v);
      }
      return groups;
    }

    /** The constraints of the groups, in order. */
    List<String> constraints() {
      return groups().stream().map(g -> string(member(g, "constraint"))).toList();
    }

    /** The paths of all listed occurrences, in order. */
    List<String> paths() {
      List<String> paths = new ArrayList<>();
      for (JsonObject g : groups()) {
        for (JsonValue o : ((JsonArray) member(g, "occurrences")).elements()) {
          JsonValue p = ((JsonObject) o).members().get("path");
          paths.add(p == null ? "" : string(p));
        }
      }
      return paths;
    }
  }

  static JsonValue member(JsonObject o, String... names) {
    JsonValue v = o;
    for (String n : names) {
      v = Objects.requireNonNull(((JsonObject) v).members().get(n), n);
    }
    return v;
  }

  static long number(JsonValue v) {
    return ((JsonNumber) v).bigDecimalValue().longValueExact();
  }

  static String string(JsonValue v) {
    return ((JsonString) v).value();
  }

  /**
   * Runs the check.
   *
   * @param snapshot the snapshot root (a file or a directory)
   * @param files the listed files of a directory snapshot
   * @param bundle the bundle bytes, or {@code null} if the artifact is not available
   * @param parameters the parameters
   * @param configuration the check configuration, or {@code null}
   * @param output the output directory
   */
  static Run run(
      Path snapshot,
      List<String> files,
      byte @Nullable [] bundle,
      String parameters,
      @Nullable String configuration,
      Path output)
      throws Exception {
    JsonObject params = json(parameters);
    ArtifactRef ref =
        ArtifactRef.read(Objects.requireNonNull(params.members().get("schema"))).value();
    CheckContext context =
        new CheckContext(
            snapshot,
            files,
            params,
            XmlSchemaConformityCheck.DEFINITION,
            definition(),
            configuration == null ? null : json(configuration),
            output,
            Instant.parse("2026-01-01T00:00:00Z"),
            r -> r.equals(ref) && bundle != null ? Optional.of(bundle.clone()) : Optional.empty());
    CheckResult result = new XmlSchemaConformityCheck().execute(context);
    String evidence =
        Files.readString(output.resolve(result.evidence().get(0).path()), StandardCharsets.UTF_8);
    return new Run(result, evidence);
  }

  /**
   * Writes the files into a fresh directory snapshot under {@code tmp} and runs the check on all of
   * them.
   */
  static Run files(
      Path tmp,
      Map<String, String> files,
      byte @Nullable [] bundle,
      @Nullable String configuration,
      String... entrySchemas)
      throws Exception {
    int n = RUNS.incrementAndGet();
    Path snapshot = Files.createDirectories(tmp.resolve("snapshot-" + n));
    for (Map.Entry<String, String> e : files.entrySet()) {
      Path file = snapshot.resolve(e.getKey());
      Files.createDirectories(Objects.requireNonNull(file.getParent()));
      Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
    }
    byte[] parametersBundle = bundle == null ? new byte[] {1} : bundle;
    return run(
        snapshot,
        List.copyOf(files.keySet()),
        bundle,
        parameters(parametersBundle, entrySchemas),
        configuration,
        tmp.resolve("out-" + n));
  }

  /** Runs the standard test bundle on the files. */
  static Run standard(Path tmp, Map<String, String> files) throws Exception {
    return files(tmp, files, TestBundles.standardZip(), null, TestBundles.ENTRY);
  }

  /** Runs the standard test bundle on one file {@code a.xml}. */
  static Run standard(Path tmp, String document) throws Exception {
    return standard(tmp, Map.of("a.xml", document));
  }
}
