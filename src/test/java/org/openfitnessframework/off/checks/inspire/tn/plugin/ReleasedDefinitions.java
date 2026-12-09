package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

/**
 * The released-definitions test (PROJ-12 AC-13, AC-14): a definition that a release preparation
 * recorded in {@code src/build/released-definitions.json} never changes its bytes. A definition in
 * the JAR with the id and version of a recorded one but other bytes fails; a recorded definition
 * missing from the JAR fails unless {@code CHANGELOG.md} names its id in a {@code ### Removed}
 * subsection. The record grows only through {@code scripts/release/prepare}.
 */
public final class ReleasedDefinitions {

  /** The record, relative to the project root. */
  public static final String RECORD = "src/build/released-definitions.json";

  private static final Pattern REMOVED =
      Pattern.compile(
          "^### Removed[ \\t]*$(.*?)(?=^#{1,3} |\\z)", Pattern.MULTILINE | Pattern.DOTALL);

  /**
   * One definition: id, version, SHA-256 of its bytes.
   *
   * @param id the definition id
   * @param version the definition version
   * @param sha256 the lower-case hex SHA-256 of the document's bytes
   */
  public record Definition(String id, String version, String sha256) {

    String key() {
      return id + " version " + version;
    }
  }

  private ReleasedDefinitions() {}

  /**
   * The definitions in a JAR: every {@code definitions/*.json} entry with its id and version.
   *
   * @param jar the plug-in JAR
   * @return the definitions by "id version"
   */
  public static Map<String, Definition> inJar(PluginJar jar) {
    Map<String, Definition> found = new LinkedHashMap<>();
    for (String name : jar.names()) {
      if (!name.startsWith("definitions/") || !name.endsWith(".json")) {
        continue;
      }
      byte[] bytes = Objects.requireNonNull(jar.bytes(name), name);
      JsonObject document = (JsonObject) OffJson.parse(bytes).value();
      Definition d =
          new Definition(
              text(document, "id"), text(document, "version"), Digests.sha256(bytes).value());
      found.put(d.key(), d);
    }
    return found;
  }

  /**
   * The recorded definitions with the plug-in version whose preparation recorded each.
   *
   * @param record the bytes of the record
   * @return the recorded definitions and their {@code recordedBy}
   */
  public static Map<Definition, String> recorded(byte[] record) {
    JsonObject root = (JsonObject) OffJson.parse(record).value();
    Map<Definition, String> found = new LinkedHashMap<>();
    for (JsonValue entry : ((JsonArray) member(root, "definitions")).elements()) {
      JsonObject e = (JsonObject) entry;
      JsonObject digest = (JsonObject) member(e, "digest");
      if (!text(digest, "algorithm").equals("sha-256")) {
        throw new IllegalArgumentException(RECORD + ": digest algorithm must be sha-256");
      }
      found.put(
          new Definition(text(e, "id"), text(e, "version"), text(digest, "value")),
          text(e, "recordedBy"));
    }
    return found;
  }

  /**
   * Compares the JAR's definitions with the record.
   *
   * @param jarName the JAR's file name, for the messages
   * @param inJar the JAR's definitions ({@link #inJar})
   * @param record the record's bytes
   * @param changelog the bytes of {@code CHANGELOG.md}
   * @return one message per changed or silently removed recorded definition; empty if none
   */
  public static List<String> check(
      String jarName, Map<String, Definition> inJar, byte[] record, byte[] changelog) {
    String removed = removedNotes(new String(changelog, UTF_8));
    List<String> problems = new ArrayList<>();
    for (Map.Entry<Definition, String> entry : recorded(record).entrySet()) {
      Definition then = entry.getKey();
      Definition now = inJar.get(then.key());
      if (now == null) {
        if (!removed.contains(then.id())) {
          problems.add(
              jarName
                  + ": the released definition "
                  + then.key()
                  + " (recorded by the preparation of "
                  + entry.getValue()
                  + ") is missing; removing a released definition needs a note naming its id"
                  + " under \"### Removed\" in CHANGELOG.md");
        }
      } else if (!now.sha256().equals(then.sha256())) {
        problems.add(
            jarName
                + ": the released definition "
                + then.key()
                + " (recorded by the preparation of "
                + entry.getValue()
                + ") has changed: sha-256 "
                + now.sha256()
                + ", recorded "
                + then.sha256()
                + "; a released definition never changes its bytes, a change needs a new"
                + " definition version");
      }
    }
    return problems;
  }

  /** The text of every "### Removed" subsection of the changelog. */
  static String removedNotes(String changelog) {
    StringBuilder all = new StringBuilder();
    Matcher m = REMOVED.matcher(changelog);
    while (m.find()) {
      all.append(m.group(1)).append('\n');
    }
    return all.toString();
  }

  private static JsonValue member(JsonObject object, String name) {
    JsonValue value = object.members().get(name);
    if (value == null) {
      throw new IllegalArgumentException("missing member " + name);
    }
    return value;
  }

  private static String text(JsonObject object, String name) {
    return ((JsonString) member(object, name)).value();
  }
}
