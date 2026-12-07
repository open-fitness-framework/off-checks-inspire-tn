package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.definition.DefinitionEntry;
import org.openfitnessframework.off.core.definition.DefinitionPlugin;
import org.openfitnessframework.off.core.definition.SupportedDefinitions;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonBoolean;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionDefinition;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.core.value.Uris;
import org.openfitnessframework.off.engine.spi.Check;

/**
 * The manifest consistency test of a plug-in JAR (PROJ-3 AC-8 to AC-13): the plug-in manifest rules
 * of off-engine PROJ-19 (format v1) and this project's own rules, as {@code ofe checks list
 * --verify} will apply them.
 *
 * <p>The rules run in three steps. (1) The shape of the manifest; when it is broken, the other
 * steps are skipped because they would only repeat the problem. (2) Paths, definition documents,
 * order, versions and duplicates. (3) The classes of the service file, loaded from the JAR in a
 * class loader of their own, compared with the manifest. Every finding names the JAR, the {@link
 * Rule}, and the check and definition where the rule concerns one.
 */
public final class ManifestConsistency {

  /** The plug-in manifest entry. */
  public static final String MANIFEST_ENTRY = "META-INF/ofe/plugin-manifest.json";

  /** The {@code Check} service file entry. */
  public static final String SERVICE_ENTRY = "META-INF/services/" + Check.class.getName();

  /** The format id of plug-in manifest v1 (off-engine PROJ-19 AC-1). */
  public static final String FORMAT_V1 =
      "https://open-fitness-framework.org/ofe/plugin-manifest/v1";

  /** The largest manifest: 1 MiB (PROJ-19 AC-3). */
  public static final int MAX_MANIFEST_BYTES = 1 << 20;

  /** The rules, each with the criterion it comes from. */
  public enum Rule {
    /** A service file needs a manifest and the other way round (AC-8, PROJ-19 EC-11). */
    MANIFEST_AND_SERVICE_FILE("the JAR has both a Check service file and a plug-in manifest"),
    /** At most 1 MiB (AC-8). */
    MANIFEST_SIZE("the plug-in manifest is at most 1 MiB"),
    /** Strict JSON object (AC-8). */
    MANIFEST_JSON("the plug-in manifest is a JSON object"),
    /** Exactly {@code format} and {@code checks} (AC-8). */
    MANIFEST_MEMBERS("the plug-in manifest has exactly the members format and checks"),
    /** {@code format} is v1 (AC-8). */
    MANIFEST_FORMAT("format is " + FORMAT_V1),
    /** {@code checks} is a non-empty array (AC-8). */
    MANIFEST_CHECKS("checks is a non-empty array of objects"),
    /** Exactly {@code id}, {@code version}, {@code definitions} (AC-8). */
    CHECK_MEMBERS("a check has exactly the members id, version and definitions"),
    /** The check id is an absolute URI (AC-8). */
    CHECK_ID("a check id is an absolute URI"),
    /** The check version is non-blank (AC-8). */
    CHECK_VERSION("a check version is a non-blank string"),
    /** {@code definitions} is a non-empty array (AC-8). */
    CHECK_DEFINITIONS("definitions is a non-empty array of objects"),
    /** Exactly {@code definition}, {@code path}, {@code definitionPlugin} (AC-8). */
    DEFINITION_MEMBERS(
        "a definition has exactly the members definition, path and definitionPlugin"),
    /** An {@code ArtifactRef} with a SHA-256 digest (AC-8). */
    DEFINITION_REF("definition is an ArtifactRef with id and a sha-256 digest"),
    /** {@code definitionPlugin} is a boolean (AC-8). */
    DEFINITION_PLUGIN_FLAG("definitionPlugin is a boolean"),
    /** Relative, {@code /}, no {@code .} or {@code ..} (AC-9, PROJ-19 EC-2). */
    PATH_FORM("a path is a relative string with / as separator and no ., .. or empty segment"),
    /** Under {@code definitions/} (AC-9). */
    PATH_LOCATION("a path lies under definitions/"),
    /** Names a file entry (AC-9, PROJ-19 EC-2). */
    PATH_ENTRY("a path names a file entry of the JAR, not a directory"),
    /** The bytes match the digest (AC-9). */
    DEFINITION_DIGEST("the bytes at the path match the definition's digest"),
    /** A valid {@code AssertionDefinition} (AC-9). */
    DEFINITION_VALID("the bytes at the path are a valid AssertionDefinition according to off-core"),
    /** The document's id is the definition's id (AC-9). */
    DEFINITION_ID("the document's id equals the definition's id"),
    /** The service file's classes load and are checks (AC-10). */
    CHECK_CLASS("every class of the service file loads from the JAR and is a Check"),
    /** Service file and manifest list the same checks (AC-10). */
    CHECKS_ONE_TO_ONE("the service file and the manifest list the same checks, one to one"),
    /** No check id twice (AC-10, PROJ-19 EC-4). */
    DUPLICATE_CHECK_ID("no check id appears twice"),
    /** No definition claimed twice (AC-10, PROJ-19 EC-4). */
    DUPLICATE_DEFINITION("no definition is claimed by two checks"),
    /** {@code version()} equals the manifest (AC-10). */
    VERSION_MATCH("the check's version() equals its manifest version"),
    /** {@code definitions()} equals the manifest (AC-10). */
    DEFINITIONS_MATCH("the check's definitions() equal its manifest definitions"),
    /** {@code definitionPlugin(ref)} agrees with the flag (AC-10, PROJ-19 EC-3). */
    DEFINITION_PLUGIN_MATCH(
        "definitionPlugin(ref) supplies a plug-in for the definition exactly when the manifest says"
            + " true"),
    /** {@code openDefinition} returns the bytes at the path (AC-11). */
    OPEN_DEFINITION_BYTES("openDefinition(ref) returns exactly the bytes at the manifest path"),
    /** The manifest version is the plug-in version (AC-12). */
    PLUGIN_VERSION("every check's version is the plug-in version"),
    /** Checks sorted by id (AC-13). */
    MANIFEST_SORTED("the manifest lists its checks sorted by id"),
    /** Service file sorted, one class per line (AC-13). */
    SERVICE_FILE_SORTED("the service file lists its classes sorted, one per line, each once");

    private final String text;

    Rule(String text) {
      this.text = text;
    }

    /**
     * What the rule demands.
     *
     * @return the text
     */
    public String text() {
      return text;
    }
  }

  /**
   * One broken rule.
   *
   * @param jar the JAR file name
   * @param rule the rule
   * @param check the check id where the rule concerns one, else {@code null}
   * @param definition the definition id where the rule concerns one, else {@code null}
   * @param message what was found
   */
  public record Finding(
      String jar, Rule rule, @Nullable String check, @Nullable String definition, String message) {

    @Override
    public String toString() {
      StringBuilder s = new StringBuilder(jar).append(": ").append(rule).append(" (");
      s.append(rule.text()).append(')');
      if (check != null) {
        s.append(", check ").append(check);
      }
      if (definition != null) {
        s.append(", definition ").append(definition);
      }
      return s.append(": ").append(message).toString();
    }
  }

  /** A definition entry of the manifest after step 1. */
  private record Entry(ArtifactRef ref, String path, boolean plugin) {}

  /** A check entry of the manifest after step 1. */
  private record Declared(String id, String version, List<Entry> definitions) {}

  private final PluginJar jar;
  private final String pluginVersion;
  private final List<Finding> findings = new ArrayList<>();

  private ManifestConsistency(PluginJar jar, String pluginVersion) {
    this.jar = jar;
    this.pluginVersion = pluginVersion;
  }

  /**
   * Applies every rule to a JAR.
   *
   * @param jar the JAR
   * @param pluginVersion the plug-in version (the Maven project version)
   * @return the findings; empty if the JAR is consistent, or if it has neither a service file nor a
   *     manifest (a JAR without checks)
   */
  public static List<Finding> check(PluginJar jar, String pluginVersion) {
    ManifestConsistency run = new ManifestConsistency(jar, pluginVersion);
    run.run();
    return List.copyOf(run.findings);
  }

  /**
   * The definitions the manifest declares, for the pin test (AC-15).
   *
   * @param jar the JAR
   * @return the references; empty without a manifest
   * @throws AssertionError if the manifest is broken
   */
  public static Set<ArtifactRef> declaredDefinitions(PluginJar jar) {
    ManifestConsistency run = new ManifestConsistency(jar, "");
    List<Declared> declared = run.shape();
    if (!run.findings.isEmpty()) {
      throw new AssertionError("the plug-in manifest is broken: " + run.findings);
    }
    Set<ArtifactRef> refs = new LinkedHashSet<>();
    declared.forEach(c -> c.definitions().forEach(d -> refs.add(d.ref())));
    return refs;
  }

  /**
   * The check ids the manifest declares, for the engine harness (AC-16).
   *
   * @param jar the JAR
   * @return the ids; empty without a manifest
   * @throws AssertionError if the manifest is broken
   */
  public static Set<String> declaredChecks(PluginJar jar) {
    ManifestConsistency run = new ManifestConsistency(jar, "");
    List<Declared> declared = run.shape();
    if (!run.findings.isEmpty()) {
      throw new AssertionError("the plug-in manifest is broken: " + run.findings);
    }
    Set<String> ids = new LinkedHashSet<>();
    declared.forEach(c -> ids.add(c.id()));
    return ids;
  }

  private void add(Rule rule, @Nullable String check, @Nullable String definition, String message) {
    findings.add(new Finding(jar.name(), rule, check, definition, message));
  }

  private void run() {
    boolean service = jar.hasFile(SERVICE_ENTRY);
    boolean manifest = jar.hasFile(MANIFEST_ENTRY);
    if (!service && !manifest) {
      return;
    }
    List<Declared> declared = shape();
    if (!findings.isEmpty()) {
      return;
    }
    content(declared);
    List<String> services = serviceFile();
    classes(declared, services);
  }

  // ---- step 1: shape ------------------------------------------------------------------------

  /** Reads the manifest; adds findings and returns what could be read. */
  private List<Declared> shape() {
    boolean service = jar.hasFile(SERVICE_ENTRY);
    byte[] bytes = jar.bytes(MANIFEST_ENTRY);
    if (bytes == null) {
      if (service) {
        add(
            Rule.MANIFEST_AND_SERVICE_FILE,
            null,
            null,
            "the JAR has a Check service file but no " + MANIFEST_ENTRY);
      }
      return List.of();
    }
    if (!service) {
      add(
          Rule.MANIFEST_AND_SERVICE_FILE,
          null,
          null,
          "the JAR has a plug-in manifest but no " + SERVICE_ENTRY);
      return List.of();
    }
    if (bytes.length > MAX_MANIFEST_BYTES) {
      add(Rule.MANIFEST_SIZE, null, null, "the manifest has " + bytes.length + " bytes");
      return List.of();
    }
    Validation<JsonValue> parsed = OffJson.parse(bytes);
    if (!parsed.isValid() || !(parsed.value() instanceof JsonObject root)) {
      add(
          Rule.MANIFEST_JSON,
          null,
          null,
          parsed.isValid() ? "the manifest is not a JSON object" : "invalid JSON " + codes(parsed));
      return List.of();
    }
    members(root, Set.of("format", "checks"), Rule.MANIFEST_MEMBERS, null, null, "the manifest");
    JsonValue format = root.members().get("format");
    if (format != null && !(format instanceof JsonString s && s.value().equals(FORMAT_V1))) {
      add(Rule.MANIFEST_FORMAT, null, null, "format is not " + FORMAT_V1);
    }
    List<JsonObject> checks = objects(root.members().get("checks"));
    if (checks == null || checks.isEmpty()) {
      add(Rule.MANIFEST_CHECKS, null, null, "checks is missing, empty or not an array of objects");
      return List.of();
    }
    List<Declared> declared = new ArrayList<>();
    for (int i = 0; i < checks.size(); i++) {
      Declared d = check(checks.get(i), i);
      if (d != null) {
        declared.add(d);
      }
    }
    return declared;
  }

  private @Nullable Declared check(JsonObject o, int index) {
    String where = "checks[" + index + "]";
    JsonValue idValue = o.members().get("id");
    String id = idValue instanceof JsonString s ? s.value() : null;
    members(o, Set.of("id", "version", "definitions"), Rule.CHECK_MEMBERS, id, null, where);
    if (id == null || !Uris.isAbsolute(id) || !id.equals(id.strip())) {
      add(Rule.CHECK_ID, id, null, where + ": id is missing or not an absolute URI");
      id = null;
    }
    JsonValue versionValue = o.members().get("version");
    String version = versionValue instanceof JsonString s ? s.value() : null;
    if (version == null || version.isBlank()) {
      add(Rule.CHECK_VERSION, id, null, where + ": version is missing or blank");
    }
    List<JsonObject> defs = objects(o.members().get("definitions"));
    if (defs == null || defs.isEmpty()) {
      add(
          Rule.CHECK_DEFINITIONS,
          id,
          null,
          where + ": definitions is missing, empty or not an array of objects");
      return null;
    }
    List<Entry> entries = new ArrayList<>();
    for (int j = 0; j < defs.size(); j++) {
      Entry e = definition(defs.get(j), id, where + ".definitions[" + j + "]");
      if (e != null) {
        entries.add(e);
      }
    }
    return id == null || version == null ? null : new Declared(id, version, entries);
  }

  private @Nullable Entry definition(JsonObject o, @Nullable String check, String where) {
    JsonValue refValue = o.members().get("definition");
    ArtifactRef ref = null;
    String defId = null;
    if (refValue instanceof JsonObject refObject
        && refObject.members().get("id") instanceof JsonString s) {
      defId = s.value();
    }
    members(
        o,
        Set.of("definition", "path", "definitionPlugin"),
        Rule.DEFINITION_MEMBERS,
        check,
        defId,
        where);
    if (refValue != null) {
      Validation<ArtifactRef> read = ArtifactRef.read(refValue);
      if (read.isValid() && Digest.SHA_256.equals(read.value().digest().algorithm())) {
        ref = read.value();
      } else {
        add(
            Rule.DEFINITION_REF,
            check,
            defId,
            where + ": definition is not an ArtifactRef with a sha-256 digest " + codes(read));
      }
    }
    JsonValue flag = o.members().get("definitionPlugin");
    if (flag != null && !(flag instanceof JsonBoolean)) {
      add(Rule.DEFINITION_PLUGIN_FLAG, check, defId, where + ": definitionPlugin is not a boolean");
    }
    JsonValue path = o.members().get("path");
    if (path != null && !(path instanceof JsonString)) {
      add(Rule.PATH_FORM, check, defId, where + ": path is not a string");
    }
    if (ref == null || !(path instanceof JsonString p) || !(flag instanceof JsonBoolean b)) {
      return null;
    }
    return new Entry(ref, p.value(), b.value());
  }

  private void members(
      JsonObject o,
      Set<String> expected,
      Rule rule,
      @Nullable String check,
      @Nullable String definition,
      String where) {
    Set<String> missing = new TreeSet<>(expected);
    missing.removeAll(o.members().keySet());
    Set<String> unknown = new TreeSet<>(o.members().keySet());
    unknown.removeAll(expected);
    if (!missing.isEmpty() || !unknown.isEmpty()) {
      add(rule, check, definition, where + ": missing " + missing + ", unknown " + unknown);
    }
  }

  private static @Nullable List<JsonObject> objects(@Nullable JsonValue value) {
    if (!(value instanceof JsonArray array)) {
      return null;
    }
    List<JsonObject> list = new ArrayList<>();
    for (JsonValue element : array.elements()) {
      if (!(element instanceof JsonObject o)) {
        return null;
      }
      list.add(o);
    }
    return list;
  }

  private static String codes(Validation<?> validation) {
    Set<String> codes = new TreeSet<>();
    validation.violations().forEach(v -> codes.add(v.code().name()));
    return codes.toString();
  }

  // ---- step 2: content ----------------------------------------------------------------------

  private void content(List<Declared> declared) {
    Map<String, Integer> ids = new HashMap<>();
    Map<ArtifactRef, String> claimed = new HashMap<>();
    String previous = null;
    for (Declared check : declared) {
      if (ids.merge(check.id(), 1, Integer::sum) == 2) {
        add(Rule.DUPLICATE_CHECK_ID, check.id(), null, "the manifest lists the check id twice");
      }
      if (previous != null && previous.compareTo(check.id()) > 0) {
        add(Rule.MANIFEST_SORTED, check.id(), null, "listed after " + previous);
      }
      previous = check.id();
      if (!check.version().equals(pluginVersion)) {
        add(
            Rule.PLUGIN_VERSION,
            check.id(),
            null,
            "the manifest version "
                + check.version()
                + " is not the plug-in version "
                + pluginVersion);
      }
      for (Entry entry : check.definitions()) {
        String other = claimed.putIfAbsent(entry.ref(), check.id());
        if (other != null) {
          add(
              Rule.DUPLICATE_DEFINITION,
              check.id(),
              entry.ref().id(),
              "the definition is also claimed by check " + other);
        }
        document(check.id(), entry);
      }
    }
  }

  /** The path rules of AC-9; returns whether the path names a file entry. */
  private boolean pathRules(String check, Entry entry, boolean report) {
    String path = entry.path();
    String defId = entry.ref().id();
    boolean form =
        !path.isEmpty()
            && !path.startsWith("/")
            && path.indexOf('\\') < 0
            && path.indexOf(':') < 0
            && Arrays.stream(path.split("/", -1))
                .noneMatch(s -> s.isEmpty() || s.equals(".") || s.equals(".."));
    if (!form) {
      if (report) {
        add(Rule.PATH_FORM, check, defId, "the path \"" + path + "\" is not a clean relative path");
      }
      return false;
    }
    if (!path.startsWith("definitions/")) {
      if (report) {
        add(Rule.PATH_LOCATION, check, defId, "the path " + path + " is not under definitions/");
      }
    }
    if (!jar.hasFile(path)) {
      if (report) {
        add(
            Rule.PATH_ENTRY,
            check,
            defId,
            jar.isDirectory(path)
                ? "the path " + path + " names a directory"
                : "the path " + path + " names no entry of the JAR");
      }
      return false;
    }
    return true;
  }

  private void document(String check, Entry entry) {
    if (!pathRules(check, entry, true)) {
      return;
    }
    String defId = entry.ref().id();
    byte[] bytes = jar.bytes(entry.path());
    if (bytes == null) {
      return;
    }
    Digest actual = Digests.sha256(bytes);
    if (!actual.equals(entry.ref().digest())) {
      add(
          Rule.DEFINITION_DIGEST,
          check,
          defId,
          "the bytes at " + entry.path() + " have sha-256 " + actual.value());
    }
    Validation<AssertionDefinition> read = AssertionDefinition.read(bytes);
    // the document alone, under its own id: a different id is DEFINITION_ID, not DEFINITION_VALID
    Validation<SupportedDefinitions> supported =
        read.isValid()
            ? SupportedDefinitions.build(
                List.of(
                    DefinitionEntry.genericOnly(new ArtifactRef(read.value().id(), actual), bytes)))
            : null;
    if (!read.isValid() || supported == null || !supported.isValid()) {
      add(
          Rule.DEFINITION_VALID,
          check,
          defId,
          "the document at "
              + entry.path()
              + " is refused "
              + codes(supported == null ? read : supported));
      return;
    }
    if (!read.value().id().equals(defId)) {
      add(Rule.DEFINITION_ID, check, defId, "the document at " + entry.path() + " has another id");
    }
  }

  private List<String> serviceFile() {
    byte[] bytes = jar.bytes(SERVICE_ENTRY);
    if (bytes == null) {
      return List.of();
    }
    String text = new String(bytes, StandardCharsets.UTF_8);
    List<String> lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
    if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
      lines.remove(lines.size() - 1);
    }
    List<String> classes = new ArrayList<>();
    String previous = null;
    boolean sorted = true;
    for (String line : lines) {
      if (line.isEmpty()
          || !line.equals(line.strip())
          || line.contains("#")
          || line.contains(" ")) {
        sorted = false;
        String name = line.replaceAll("#.*", "").strip();
        if (!name.isEmpty()) {
          classes.add(name);
        }
        continue;
      }
      if (previous != null && previous.compareTo(line) >= 0) {
        sorted = false;
      }
      previous = line;
      classes.add(line);
    }
    if (!sorted) {
      add(
          Rule.SERVICE_FILE_SORTED,
          null,
          null,
          "the service file is not one class per line, sorted, each once (no comments or blank"
              + " lines)");
    }
    return classes;
  }

  // ---- step 3: classes ----------------------------------------------------------------------

  private void classes(List<Declared> declared, List<String> services) {
    try (URLClassLoader loader =
        new URLClassLoader(
            "consistency-" + jar.name(),
            new URL[] {jar.file().toUri().toURL()},
            ManifestConsistency.class.getClassLoader())) {
      Map<String, Check> loaded = new LinkedHashMap<>();
      for (String name : new LinkedHashSet<>(services)) {
        Check check = load(loader, name);
        if (check != null) {
          loaded.put(name, check);
        }
      }
      if (loaded.size() != new LinkedHashSet<>(services).size()) {
        return;
      }
      compare(declared, loaded);
    } catch (IOException e) {
      add(Rule.CHECK_CLASS, null, null, "the JAR cannot be opened as a class path");
    }
  }

  private @Nullable Check load(ClassLoader loader, String name) {
    try {
      Class<?> type = Class.forName(name, true, loader);
      if (!loader.equals(type.getClassLoader())) {
        add(
            Rule.CHECK_CLASS,
            null,
            null,
            "the class " + name + " is loaded from the class path, not from the JAR");
        return null;
      }
      if (!Check.class.isAssignableFrom(type)) {
        add(Rule.CHECK_CLASS, null, null, "the class " + name + " is not a Check");
        return null;
      }
      return (Check) type.getConstructor().newInstance();
    } catch (ClassNotFoundException
        | LinkageError
        | NoSuchMethodException
        | InstantiationException
        | IllegalAccessException
        | InvocationTargetException
        | RuntimeException e) {
      add(
          Rule.CHECK_CLASS,
          null,
          null,
          "the class "
              + name
              + " cannot be loaded and created ("
              + e.getClass().getSimpleName()
              + ")");
      return null;
    }
  }

  private void compare(List<Declared> declared, Map<String, Check> loaded) {
    Map<String, Integer> manifestCount = new HashMap<>();
    declared.forEach(d -> manifestCount.merge(d.id(), 1, Integer::sum));
    Map<String, Declared> byId = new HashMap<>();
    declared.forEach(d -> byId.putIfAbsent(d.id(), d));
    Map<String, List<String>> classesById = new LinkedHashMap<>();
    Map<ArtifactRef, String> claimed = new HashMap<>();
    Map<String, Check> checks = new LinkedHashMap<>();
    for (Map.Entry<String, Check> e : loaded.entrySet()) {
      String id;
      Set<ArtifactRef> refs;
      try {
        id = e.getValue().id();
        refs = e.getValue().definitions();
      } catch (RuntimeException | LinkageError ex) {
        add(
            Rule.CHECK_CLASS,
            null,
            null,
            "the class " + e.getKey() + " fails to report its identity");
        continue;
      }
      classesById.computeIfAbsent(id, k -> new ArrayList<>()).add(e.getKey());
      checks.putIfAbsent(id, e.getValue());
      for (ArtifactRef ref : refs) {
        String other = claimed.putIfAbsent(ref, id);
        if (other != null && !other.equals(id)) {
          add(
              Rule.DUPLICATE_DEFINITION,
              id,
              ref.id(),
              "the class " + e.getKey() + " declares a definition also declared by check " + other);
        }
      }
    }
    classesById.forEach((id, classes) -> {
      if (classes.size() > 1) {
        add(Rule.DUPLICATE_CHECK_ID, id, null, "the classes " + classes + " report the same id");
      }
    });
    Set<String> ids = new TreeSet<>(byId.keySet());
    ids.addAll(classesById.keySet());
    for (String id : ids) {
      if (manifestCount.getOrDefault(id, 0) > 1
          || classesById.getOrDefault(id, List.of()).size() > 1) {
        continue; // reported as DUPLICATE_CHECK_ID
      }
      Declared d = byId.get(id);
      Check check = checks.get(id);
      if (d == null) {
        add(Rule.CHECKS_ONE_TO_ONE, id, null, "the service file's check has no manifest entry");
        continue;
      }
      if (check == null) {
        add(
            Rule.CHECKS_ONE_TO_ONE,
            id,
            null,
            "the manifest entry has no class in the service file");
        continue;
      }
      match(d, check);
    }
  }

  private void match(Declared d, Check check) {
    String version = check.version();
    if (!d.version().equals(version)) {
      add(
          Rule.VERSION_MATCH,
          d.id(),
          null,
          "version() is " + version + ", the manifest says " + d.version());
    }
    Set<ArtifactRef> fromClass = new HashSet<>(check.definitions());
    Set<ArtifactRef> fromManifest = new HashSet<>();
    d.definitions().forEach(e -> fromManifest.add(e.ref()));
    for (ArtifactRef ref : fromClass) {
      if (!fromManifest.contains(ref)) {
        add(
            Rule.DEFINITIONS_MATCH,
            d.id(),
            ref.id(),
            "definitions() declares sha-256 " + ref.digest().value() + ", the manifest does not");
      }
    }
    for (Entry entry : d.definitions()) {
      ArtifactRef ref = entry.ref();
      if (!fromClass.contains(ref)) {
        add(
            Rule.DEFINITIONS_MATCH,
            d.id(),
            ref.id(),
            "the manifest declares sha-256 " + ref.digest().value() + ", definitions() does not");
        continue;
      }
      pluginFlag(d.id(), entry, check);
      openDefinition(d.id(), entry, check);
    }
  }

  private void pluginFlag(String id, Entry entry, Check check) {
    ArtifactRef ref = entry.ref();
    Optional<DefinitionPlugin> plugin;
    try {
      plugin = check.definitionPlugin(ref);
    } catch (RuntimeException | LinkageError e) {
      add(Rule.DEFINITION_PLUGIN_MATCH, id, ref.id(), "definitionPlugin(ref) throws");
      return;
    }
    if (plugin.isPresent() != entry.plugin()) {
      add(
          Rule.DEFINITION_PLUGIN_MATCH,
          id,
          ref.id(),
          "definitionPlugin(ref) "
              + (plugin.isPresent() ? "supplies a plug-in" : "supplies none")
              + ", the manifest says "
              + entry.plugin());
    } else if (plugin.isPresent() && !ref.equals(plugin.get().definition())) {
      add(
          Rule.DEFINITION_PLUGIN_MATCH,
          id,
          ref.id(),
          "the plug-in's definition() is not the definition's ArtifactRef");
    }
  }

  private void openDefinition(String id, Entry entry, Check check) {
    if (!pathRules(id, entry, false)) {
      return; // the path is reported in step 2
    }
    byte[] expected = jar.bytes(entry.path());
    byte[] actual;
    try (InputStream in = check.openDefinition(entry.ref())) {
      actual = in == null ? null : in.readAllBytes();
    } catch (IOException | RuntimeException | LinkageError e) {
      actual = null;
    }
    if (actual == null || expected == null || !Arrays.equals(actual, expected)) {
      add(
          Rule.OPEN_DEFINITION_BYTES,
          id,
          entry.ref().id(),
          actual == null
              ? "openDefinition(ref) supplies no document"
              : "openDefinition(ref) returns other bytes than " + entry.path());
    }
  }
}
