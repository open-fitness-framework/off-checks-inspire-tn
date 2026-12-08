package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.codelist.CodelistConformanceCheck;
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
import org.openfitnessframework.off.core.model.ExecutionStatus;
import org.openfitnessframework.off.core.value.TypedValue;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * Runs the codelist check directly through a {@link CheckContext}, without the engine: the unit
 * tests' way to reach every branch quickly. The engine harness tests ({@code *IT}) run the packaged
 * JAR.
 */
final class Measure {

  static final String GML = "http://www.opengis.net/gml/3.2";
  static final String TN_RO = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";
  static final String TN = "http://inspire.ec.europa.eu/schemas/tn/4.0";
  static final String CODELIST = "http://inspire.ec.europa.eu/codelist/";

  private static final AtomicInteger RUNS = new AtomicInteger();

  private Measure() {}

  /** The bytes of a vendored TN codelist snapshot. */
  static byte[] tnCodelist(String name) {
    try {
      return Files.readAllBytes(
          Path.of("artifacts", "inspire-codelist-" + name + "-2026-12-08.en.json"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The id under which a test hands a codelist snapshot to the check. */
  static String artifactId(String name) {
    return "https://example.org/artifacts/codelists/" + name;
  }

  /**
   * A Re3gistry-like snapshot written at test time.
   *
   * @param id the codelist id
   * @param extensibility the last segment of the extensibility id
   * @param items pairs of item id and status
   */
  static byte[] snapshot(String id, String extensibility, String... items) {
    StringBuilder sb = new StringBuilder();
    sb.append("{\"codelist\": {\"id\": \"").append(id).append("\", ");
    sb.append("\"extensibility\": {\"uri\": \"http://example.org/registry/extensibility/")
        .append(extensibility)
        .append("\"}, \"containeditems\": [");
    for (int i = 0; i < items.length; i += 2) {
      sb.append(i == 0 ? "" : ", ")
          .append("{\"value\": {\"id\": \"")
          .append(items[i])
          .append("\", \"status\": {\"id\": \"http://example.org/registry/status/")
          .append(items[i + 1])
          .append("\"}}}");
    }
    return sb.append("]}}").toString().getBytes(StandardCharsets.UTF_8);
  }

  static AssertionDefinition definition() {
    try (InputStream in =
        Objects.requireNonNull(
            new CodelistConformanceCheck().openDefinition(CodelistConformanceCheck.DEFINITION))) {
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
    return "{\"id\": \""
        + id
        + "\", \"digest\": {\"algorithm\": \"sha-256\", \"value\": \""
        + Digests.sha256(bytes).value()
        + "\"}}";
  }

  /** A JSON element name. */
  static String name(String namespace, String local) {
    return "{\"namespace\": \"" + namespace + "\", \"localName\": \"" + local + "\"}";
  }

  /** What one test hands to the check. */
  static final class Setup {
    final Map<String, String> files = new LinkedHashMap<>();
    final Map<ArtifactRef, byte[]> artifacts = new HashMap<>();
    final List<String> bindings = new ArrayList<>();
    @Nullable String configuration;

    Setup file(String name, String content) {
      files.put(name, content);
      return this;
    }

    /** Adds a codelist snapshot under a name and returns its ArtifactRef JSON. */
    String codelist(String name, byte[] bytes) {
      String ref = refJson(artifactId(name), bytes);
      artifacts.put(ArtifactRef.read(json(ref)).value(), bytes.clone());
      return ref;
    }

    /** Binds a property to a codelist; {@code extra} are further members, e.g. voidValues. */
    Setup bind(String namespace, String local, String codelistRef, String... extra) {
      StringBuilder sb = new StringBuilder("{\"property\": ").append(name(namespace, local));
      sb.append(", \"codelist\": ").append(codelistRef);
      for (String e : extra) {
        sb.append(", ").append(e);
      }
      bindings.add(sb.append('}').toString());
      return this;
    }

    /** Binds a property to a vendored TN codelist. */
    Setup bindTn(String namespace, String local, String codelist, String... extra) {
      return bind(namespace, local, codelist(codelist, tnCodelist(codelist)), extra);
    }

    Setup configuration(String json) {
      configuration = json;
      return this;
    }

    String parameters() {
      return "{\"bindings\": [" + String.join(", ", bindings) + "]}";
    }

    Run run(Path tmp) throws Exception {
      int n = RUNS.incrementAndGet();
      Path snapshot = Files.createDirectories(tmp.resolve("snapshot-" + n));
      for (Map.Entry<String, String> e : files.entrySet()) {
        Path file = snapshot.resolve(e.getKey());
        Files.createDirectories(Objects.requireNonNull(file.getParent()));
        Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
      }
      return Measure.run(
          snapshot,
          List.copyOf(files.keySet()),
          artifacts,
          parameters(),
          configuration,
          tmp.resolve("out-" + n));
    }
  }

  static Setup setup() {
    return new Setup();
  }

  /** Runs the check on a snapshot directory. */
  static Run run(
      Path snapshot,
      List<String> files,
      Map<ArtifactRef, byte[]> artifacts,
      String parameters,
      @Nullable String configuration,
      Path output)
      throws Exception {
    CheckContext context =
        new CheckContext(
            snapshot,
            files,
            json(parameters),
            CodelistConformanceCheck.DEFINITION,
            definition(),
            configuration == null ? null : json(configuration),
            output,
            Instant.parse("2026-01-01T00:00:00Z"),
            r -> {
              byte[] b = artifacts.get(r);
              return b == null ? Optional.empty() : Optional.of(b.clone());
            });
    CheckResult result = new CodelistConformanceCheck().execute(context);
    byte[] evidence = Files.readAllBytes(output.resolve(result.evidence().get(0).path()));
    return new Run((CheckResult.Measurement) result, new String(evidence, StandardCharsets.UTF_8));
  }

  /** A feature collection with the usual TN prefixes around the members. */
  static String gml(String... members) {
    StringBuilder sb = new StringBuilder();
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    sb.append("<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\"");
    sb.append(" xmlns:gml=\"").append(GML).append('"');
    sb.append(" xmlns:tn-ro=\"").append(TN_RO).append('"');
    sb.append(" xmlns:tn=\"").append(TN).append('"');
    sb.append(" xmlns:net=\"http://inspire.ec.europa.eu/schemas/net/4.0\"");
    sb.append(" xmlns:xlink=\"http://www.w3.org/1999/xlink\"");
    sb.append(" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n");
    for (String m : members) {
      sb.append("  <wfs:member>").append(m).append("</wfs:member>\n");
    }
    return sb.append("</wfs:FeatureCollection>\n").toString();
  }

  /** A form-of-way object with one property element. */
  static String formOfWay(String id, String property) {
    return "<tn-ro:FormOfWay gml:id=\"" + id + "\">" + property + "</tn-ro:FormOfWay>";
  }

  /** A {@code tn-ro:formOfWay} with an href. */
  static String fow(String href) {
    return "<tn-ro:formOfWay xlink:href=\"" + href + "\"/>";
  }

  /**
   * The outcome of one direct run.
   *
   * @param result the check result
   * @param evidence the evidence text (UTF-8 bytes, compared as text)
   */
  record Run(CheckResult.Measurement result, String evidence) {

    ExecutionStatus status() {
      return result.status();
    }

    @Nullable String value() {
      TypedValue v = result.value();
      return v == null ? null : v.value();
    }

    @Nullable String unit() {
      TypedValue v = result.value();
      return v == null ? null : v.unit();
    }

    String detail(String name) {
      JsonObject details = Objects.requireNonNull(result.details());
      return ((JsonString) Objects.requireNonNull(details.members().get(name))).value();
    }

    JsonObject json() {
      return Measure.json(evidence());
    }

    long count(String name) {
      return number(member(json(), "counts", name));
    }

    long bindingCount(int binding, String name) {
      JsonObject b = (JsonObject) ((JsonArray) member(json(), "bindings")).elements().get(binding);
      return number(member(b, "counts", name));
    }

    List<JsonObject> groups() {
      List<JsonObject> groups = new ArrayList<>();
      for (JsonValue v : ((JsonArray) member(json(), "groups")).elements()) {
        groups.add((JsonObject) v);
      }
      return groups;
    }

    List<String> codes() {
      return groups().stream().map(g -> string(member(g, "code"))).toList();
    }

    List<String> messages() {
      return groups().stream().map(g -> string(member(g, "message"))).toList();
    }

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
}
