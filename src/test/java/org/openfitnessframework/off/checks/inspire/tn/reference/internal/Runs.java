package org.openfitnessframework.off.checks.inspire.tn.reference.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.reference.XmlReferenceResolutionCheck;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.AssertionDefinition;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * Runs the reference check directly through a {@link CheckContext}, without the engine: the unit
 * tests' way to reach every branch quickly. The engine harness tests ({@code *IT}) run the packaged
 * JAR.
 */
final class Runs {

  static final String GML = "http://www.opengis.net/gml/3.2";
  static final String TN_RO = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";
  static final String NET = "http://inspire.ec.europa.eu/schemas/net/4.0";
  static final String BASE = "http://inspire.ec.europa.eu/schemas/base/3.3";

  private static final AtomicInteger RUNS = new AtomicInteger();

  private Runs() {}

  static AssertionDefinition definition() {
    try (InputStream in =
        Objects.requireNonNull(
            new XmlReferenceResolutionCheck()
                .openDefinition(XmlReferenceResolutionCheck.DEFINITION))) {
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

  /** A JSON element name. */
  static String name(String namespace, String local) {
    return "{\"namespace\": \"" + namespace + "\", \"localName\": \"" + local + "\"}";
  }

  /** An entry of {@code properties}; {@code extra} are further members. */
  static String entry(String namespace, String local, String... extra) {
    StringBuilder sb = new StringBuilder("{\"property\": ").append(name(namespace, local));
    for (String e : extra) {
      sb.append(", ").append(e);
    }
    return sb.append('}').toString();
  }

  /** {@code "targetTypes": [...]} or {@code "featureTypes": [...]} with TN Road names. */
  static String types(String member, String... tnRoNames) {
    StringBuilder sb = new StringBuilder("\"").append(member).append("\": [");
    for (int i = 0; i < tnRoNames.length; i++) {
      sb.append(i == 0 ? "" : ", ").append(name(TN_RO, tnRoNames[i]));
    }
    return sb.append(']').toString();
  }

  /** The node entries of AC-21. */
  static String nodeEntries() {
    return entry(NET, "startNode", types("targetTypes", "RoadNode"))
        + ", "
        + entry(NET, "endNode", types("targetTypes", "RoadNode"))
        + ", "
        + entry(NET, "element", types("targetTypes", "RoadLink", "RoadNode"));
  }

  /** What one test hands to the check. */
  static final class Setup {
    final Map<String, String> files = new LinkedHashMap<>();
    final List<String> entries = new ArrayList<>();
    final List<String> members = new ArrayList<>();
    @Nullable String configuration;

    Setup file(String name, String content) {
      files.put(name, content);
      return this;
    }

    Setup entry(String json) {
      entries.add(json);
      return this;
    }

    Setup nodeEntries() {
      return entry(Runs.nodeEntries());
    }

    /** A further member of the parameters, e.g. {@code "fragmentScope": "snapshot"}. */
    Setup parameter(String json) {
      members.add(json);
      return this;
    }

    Setup configuration(String json) {
      configuration = json;
      return this;
    }

    String parameters() {
      StringBuilder sb = new StringBuilder("{\"properties\": [");
      sb.append(String.join(", ", entries)).append(']');
      for (String m : members) {
        sb.append(", ").append(m);
      }
      return sb.append('}').toString();
    }

    Run run(Path tmp) throws Exception {
      int n = RUNS.incrementAndGet();
      Path snapshot = Files.createDirectories(tmp.resolve("snapshot-" + n));
      for (Map.Entry<String, String> e : files.entrySet()) {
        Path file = snapshot.resolve(e.getKey());
        Files.createDirectories(Objects.requireNonNull(file.getParent()));
        Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
      }
      return Runs.run(
          snapshot,
          List.copyOf(files.keySet()),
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
      String parameters,
      @Nullable String configuration,
      Path output)
      throws Exception {
    CheckContext context =
        new CheckContext(
            snapshot,
            files,
            json(parameters),
            XmlReferenceResolutionCheck.DEFINITION,
            definition(),
            configuration == null ? null : json(configuration),
            output,
            Instant.parse("2026-01-01T00:00:00Z"),
            r -> Optional.empty());
    CheckResult result = new XmlReferenceResolutionCheck().execute(context);
    byte[] evidence = Files.readAllBytes(output.resolve(result.evidence().get(0).path()));
    return new Run((CheckResult.Test) result, new String(evidence, StandardCharsets.UTF_8));
  }

  /** A feature collection with the usual TN prefixes around the members. */
  static String gml(String... members) {
    StringBuilder sb = new StringBuilder();
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    sb.append("<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\"");
    sb.append(" xmlns:gml=\"").append(GML).append('"');
    sb.append(" xmlns:tn-ro=\"").append(TN_RO).append('"');
    sb.append(" xmlns:net=\"").append(NET).append('"');
    sb.append(" xmlns:base=\"").append(BASE).append('"');
    sb.append(" xmlns:xlink=\"http://www.w3.org/1999/xlink\"");
    sb.append(" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n");
    for (String m : members) {
      sb.append("  <wfs:member>").append(m).append("</wfs:member>\n");
    }
    return sb.append("</wfs:FeatureCollection>\n").toString();
  }

  /** A road link with its two node references. */
  static String link(String id, String start, String end) {
    return "<tn-ro:RoadLink gml:id=\""
        + id
        + "\">\n    <net:startNode xlink:href=\""
        + start
        + "\"/>\n    <net:endNode xlink:href=\""
        + end
        + "\"/>\n  </tn-ro:RoadLink>";
  }

  /** A road node, optionally with an inspireId. */
  static String node(String id) {
    return "<tn-ro:RoadNode gml:id=\""
        + id
        + "\"><net:inspireId><base:Identifier><base:localId>"
        + id
        + "</base:localId><base:namespace>https://data.example.org/tn</base:namespace>"
        + "</base:Identifier></net:inspireId></tn-ro:RoadNode>";
  }

  /** A form of way with a network reference. */
  static String formOfWay(String id, String element) {
    return "<tn-ro:FormOfWay gml:id=\""
        + id
        + "\"><net:networkRef><net:NetworkReference><net:element xlink:href=\""
        + element
        + "\"/></net:NetworkReference></net:networkRef></tn-ro:FormOfWay>";
  }

  /**
   * The outcome of one direct run.
   *
   * @param result the check result
   * @param evidence the evidence text
   */
  record Run(CheckResult.Test result, String evidence) {

    Outcome outcome() {
      return result.outcome();
    }

    JsonObject json() {
      return Runs.json(evidence());
    }

    long count(String name) {
      return number(member(json(), "counts", name));
    }

    long detail(String name) {
      return number(member(Objects.requireNonNull(result.details()), name));
    }

    JsonObject entry(int index) {
      return (JsonObject) ((JsonArray) member(json(), "properties")).elements().get(index);
    }

    long entryCount(int index, String... names) {
      String[] path = new String[names.length + 1];
      path[0] = "counts";
      System.arraycopy(names, 0, path, 1, names.length);
      return number(member(entry(index), path));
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

    List<JsonObject> occurrences(int group) {
      List<JsonObject> out = new ArrayList<>();
      for (JsonValue o : ((JsonArray) member(groups().get(group), "occurrences")).elements()) {
        out.add((JsonObject) o);
      }
      return out;
    }

    List<String> limitations() {
      return result.limitations();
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
