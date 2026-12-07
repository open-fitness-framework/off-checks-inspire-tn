package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.engine.spi.Check;

/**
 * Builds the sample plug-in JAR and its broken variants from the sources under {@code
 * src/test/sample} at test time (PROJ-3): compiles the small "third-party" library and the sample
 * checks with the JDK compiler, relocates the library into the sample's {@code .shaded} subpackage
 * (as the shade plug-in does for the real JAR) and writes a reproducible JAR.
 *
 * <p>An instance is a mutable model of one sample JAR. {@link #standard()} is the good sample; a
 * broken variant changes exactly one thing of the model before {@link #build(Path)}. The sample
 * checks answer {@code id()}, {@code version()}, {@code definitions()}, {@code openDefinition()}
 * and {@code definitionPlugin()} from a {@code Catalog} class generated from {@link #checks()} and
 * {@link #definitions()}; the plug-in manifest is generated from the same rows when the model is
 * created and can then be changed on its own.
 */
public final class SamplePlugin {

  /** Base package of the sample plug-in. */
  public static final String BASE_PACKAGE = "org.example.ofe.sample";

  /** Maven group id of the sample (its {@code META-INF/maven} metadata). */
  public static final String GROUP_ID = "org.example";

  /** Maven artifact id of the sample. */
  public static final String ARTIFACT_ID = "ofe-sample-plugin";

  /** Automatic module name of the sample. */
  public static final String MODULE_NAME = "org.example.ofe.sample";

  /** Id of the sample check. */
  public static final String SAMPLE_CHECK = "https://example.org/ofe/checks/sample";

  /** Id of the misbehaving sample check. */
  public static final String MISBEHAVING_CHECK =
      "https://example.org/ofe/checks/sample-misbehaving";

  /** Class name of the sample check. */
  public static final String SAMPLE_CLASS = BASE_PACKAGE + ".SampleCheck";

  /** Class name of the misbehaving sample check. */
  public static final String MISBEHAVING_CLASS = BASE_PACKAGE + ".MisbehavingCheck";

  /** Package of the bundled library before relocation. */
  public static final String LIBRARY_PACKAGE = "org.example.textlib";

  /** Package of the bundled library inside the sample JAR. */
  public static final String SHADED_LIBRARY_PACKAGE = BASE_PACKAGE + ".shaded." + LIBRARY_PACKAGE;

  private static final java.nio.charset.Charset UTF8 = StandardCharsets.UTF_8;
  private static final String DEFINITION_BASE = "https://example.org/defs/sample/";
  private static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2026, 12, 7, 0, 0);
  private static final Map<String, Map<String, byte[]>> COMPILED = new ConcurrentHashMap<>();

  /**
   * One sample check as its class reports it.
   *
   * @param className the class name
   * @param id the check id
   * @param version the check version
   */
  public record CheckRow(String className, String id, String version) {}

  /**
   * One definition as a sample check reports it.
   *
   * @param className the class of the check that declares it
   * @param id the definition id
   * @param digest the SHA-256 hex digest the class declares
   * @param openPath the JAR entry {@code openDefinition} returns
   * @param plugin whether {@code definitionPlugin} supplies a plug-in
   */
  public record DefinitionRow(
      String className, String id, String digest, String openPath, boolean plugin) {}

  private final String version;
  private final List<CheckRow> checks = new ArrayList<>();
  private final List<DefinitionRow> definitions = new ArrayList<>();
  private final Map<String, Object> manifest;
  private UnaryOperator<String> manifestText = UnaryOperator.identity();
  private @Nullable String serviceFile;
  private final TreeMap<String, byte[]> resources = new TreeMap<>();
  private final Set<String> directories = new TreeSet<>();
  private final Map<String, String> mainAttributes = new LinkedHashMap<>();
  private boolean manifestIncluded = true;
  private boolean relocate = true;
  private String fileName;

  private SamplePlugin(String version) {
    this.version = version;
    this.fileName = ARTIFACT_ID + "-" + version + ".jar";
    checks.add(new CheckRow(MISBEHAVING_CLASS, MISBEHAVING_CHECK, version));
    checks.add(new CheckRow(SAMPLE_CLASS, SAMPLE_CHECK, version));
    addDefinition(SAMPLE_CLASS, "contains-listed-words", false);
    addDefinition(SAMPLE_CLASS, "contains-word", true);
    addDefinition(MISBEHAVING_CLASS, "returns-null", false);
    addDefinition(MISBEHAVING_CLASS, "slow", false);
    addDefinition(MISBEHAVING_CLASS, "throws", false);
    this.manifest = manifestFromRows();
    this.serviceFile = MISBEHAVING_CLASS + "\n" + SAMPLE_CLASS + "\n";
    mainAttributes.put("Automatic-Module-Name", MODULE_NAME);
    mainAttributes.put("Implementation-Version", version);
    resources.put("META-INF/LICENSE", "Sample plug-in of the tests.\n".getBytes(UTF8));
    resources.put(
        "META-INF/maven/" + GROUP_ID + "/" + ARTIFACT_ID + "/pom.properties",
        ("artifactId=" + ARTIFACT_ID + "\ngroupId=" + GROUP_ID + "\nversion=" + version + "\n")
            .getBytes(UTF8));
  }

  /**
   * The good sample plug-in at the project version.
   *
   * @return a fresh model
   */
  public static SamplePlugin standard() {
    return new SamplePlugin(pluginVersion());
  }

  /**
   * The plug-in version: the Maven project version, handed to the tests by the POM.
   *
   * @return the version
   */
  public static String pluginVersion() {
    String version = System.getProperty("plugin.version");
    if (version == null || version.isBlank()) {
      throw new AssertionError(
          "system property plugin.version is not set; run the tests through Maven (./mvnw verify)");
    }
    return version;
  }

  /**
   * The {@code ArtifactRef} of a sample definition, e.g. {@code contains-word}.
   *
   * @param name the short name
   * @return the reference over the exact bytes of its document
   */
  public static ArtifactRef definition(String name) {
    return new ArtifactRef(DEFINITION_BASE + name + "/1.0", Digests.sha256(definitionBytes(name)));
  }

  /**
   * The bytes of a sample definition document.
   *
   * @param name the short name
   * @return the bytes
   */
  public static byte[] definitionBytes(String name) {
    return read(sources().resolve("plugin/resources/definitions/" + definitionFile(name)));
  }

  private static String definitionFile(String name) {
    return "sample-" + name + "-1.0.json";
  }

  private void addDefinition(String className, String name, boolean plugin) {
    String path = "definitions/" + definitionFile(name);
    byte[] bytes = definitionBytes(name);
    resources.put(path, bytes);
    definitions.add(
        new DefinitionRow(
            className,
            DEFINITION_BASE + name + "/1.0",
            Digests.sha256(bytes).value(),
            path,
            plugin));
  }

  private Map<String, Object> manifestFromRows() {
    List<Object> checkList = new ArrayList<>();
    checks.stream()
        .sorted(Comparator.comparing(CheckRow::id))
        .forEach(check -> {
          List<Object> defs = new ArrayList<>();
          definitions.stream()
              .filter(d -> d.className().equals(check.className()))
              .sorted(Comparator.comparing(DefinitionRow::id))
              .forEach(d -> {
                Map<String, Object> digest = new LinkedHashMap<>();
                digest.put("algorithm", "sha-256");
                digest.put("value", d.digest());
                Map<String, Object> ref = new LinkedHashMap<>();
                ref.put("id", d.id());
                ref.put("digest", digest);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("definition", ref);
                entry.put("path", d.openPath());
                entry.put("definitionPlugin", d.plugin());
                defs.add(entry);
              });
          Map<String, Object> entry = new LinkedHashMap<>();
          entry.put("id", check.id());
          entry.put("version", check.version());
          entry.put("definitions", defs);
          checkList.add(entry);
        });
    Map<String, Object> root = new LinkedHashMap<>();
    root.put("format", ManifestConsistency.FORMAT_V1);
    root.put("checks", checkList);
    return root;
  }

  /**
   * The checks as their classes report them; change them to break the classes only.
   *
   * @return the mutable rows
   */
  public List<CheckRow> checks() {
    return checks;
  }

  /**
   * The definitions as the classes report them; change them to break the classes only.
   *
   * @return the mutable rows
   */
  public List<DefinitionRow> definitions() {
    return definitions;
  }

  /**
   * The plug-in manifest as a JSON tree of maps, lists, strings, numbers and booleans; change it to
   * break the manifest only.
   *
   * @return the mutable tree
   */
  public Map<String, Object> manifest() {
    return manifest;
  }

  /**
   * A check entry of the manifest tree.
   *
   * @param index the position in {@code checks}
   * @return the mutable entry
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> manifestCheck(int index) {
    return (Map<String, Object>)
        ((List<Object>) Objects.requireNonNull(manifest.get("checks"))).get(index);
  }

  /**
   * A definition entry of the manifest tree.
   *
   * @param check the position of the check
   * @param index the position in its {@code definitions}
   * @return the mutable entry
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> manifestDefinition(int check, int index) {
    return (Map<String, Object>)
        ((List<Object>) Objects.requireNonNull(manifestCheck(check).get("definitions"))).get(index);
  }

  /**
   * Replaces the bytes of a definition document and updates its digest in the classes and in the
   * manifest, so that only the document's content changes.
   *
   * @param name the short name, e.g. {@code contains-word}
   * @param bytes the new bytes
   * @return this model
   */
  @SuppressWarnings("unchecked")
  public SamplePlugin replaceDocument(String name, byte[] bytes) {
    String id = DEFINITION_BASE + name + "/1.0";
    String digest = Digests.sha256(bytes).value();
    resources.put("definitions/" + definitionFile(name), bytes.clone());
    definitions.replaceAll(d ->
        d.id().equals(id)
            ? new DefinitionRow(d.className(), d.id(), digest, d.openPath(), d.plugin())
            : d);
    for (Object check : (List<Object>) Objects.requireNonNull(manifest.get("checks"))) {
      Map<String, Object> c = (Map<String, Object>) check;
      for (Object def : (List<Object>) Objects.requireNonNull(c.get("definitions"))) {
        Map<String, Object> ref =
            (Map<String, Object>)
                Objects.requireNonNull(((Map<String, Object>) def).get("definition"));
        if (id.equals(ref.get("id"))) {
          ((Map<String, Object>) Objects.requireNonNull(ref.get("digest"))).put("value", digest);
        }
      }
    }
    return this;
  }

  /**
   * Changes the row of one check class.
   *
   * @param className the class
   * @param change the change
   * @return this model
   */
  public SamplePlugin checkRow(String className, UnaryOperator<CheckRow> change) {
    checks.replaceAll(c -> c.className().equals(className) ? change.apply(c) : c);
    return this;
  }

  /**
   * Changes the manifest text after it was written from the tree.
   *
   * @param change the change
   * @return this model
   */
  public SamplePlugin manifestText(UnaryOperator<String> change) {
    this.manifestText = change;
    return this;
  }

  /**
   * Leaves the plug-in manifest out of the JAR.
   *
   * @return this model
   */
  public SamplePlugin withoutManifest() {
    this.manifestIncluded = false;
    return this;
  }

  /**
   * Sets the service file text, or leaves the service file out.
   *
   * @param text the text, or {@code null} for none
   * @return this model
   */
  public SamplePlugin serviceFile(@Nullable String text) {
    this.serviceFile = text;
    return this;
  }

  /**
   * Adds, replaces or removes a resource entry (not a class of the sample).
   *
   * @param name the entry name
   * @param bytes the bytes, or {@code null} to remove it
   * @return this model
   */
  public SamplePlugin resource(String name, byte @Nullable [] bytes) {
    if (bytes == null) {
      resources.remove(name);
    } else {
      resources.put(name, bytes.clone());
    }
    return this;
  }

  /**
   * Adds a directory entry.
   *
   * @param name the entry name, ending with {@code /}
   * @return this model
   */
  public SamplePlugin directory(String name) {
    directories.add(name);
    return this;
  }

  /**
   * Sets or removes an attribute of {@code META-INF/MANIFEST.MF}.
   *
   * @param name the attribute
   * @param value the value, or {@code null} to remove it
   * @return this model
   */
  public SamplePlugin mainAttribute(String name, @Nullable String value) {
    if (value == null) {
      mainAttributes.remove(name);
    } else {
      mainAttributes.put(name, value);
    }
    return this;
  }

  /**
   * Bundles the library without relocating it.
   *
   * @return this model
   */
  public SamplePlugin withoutRelocation() {
    this.relocate = false;
    return this;
  }

  /**
   * Sets the JAR file name.
   *
   * @param name the file name
   * @return this model
   */
  public SamplePlugin fileName(String name) {
    this.fileName = name;
    return this;
  }

  /**
   * The plug-in version this model was created for.
   *
   * @return the version
   */
  public String version() {
    return version;
  }

  /**
   * Applies a change to this model.
   *
   * @param change the change
   * @return this model
   */
  public SamplePlugin with(Consumer<SamplePlugin> change) {
    change.accept(this);
    return this;
  }

  /**
   * Builds the JAR.
   *
   * @param directory the directory to write it into
   * @return the JAR file
   */
  public Path build(Path directory) {
    TreeMap<String, byte[]> entries = new TreeMap<>(resources);
    classes().forEach(entries::put);
    if (manifestIncluded) {
      entries.put(
          ManifestConsistency.MANIFEST_ENTRY,
          manifestText.apply(Json.write(manifest)).getBytes(UTF8));
    }
    if (serviceFile != null) {
      entries.put(ManifestConsistency.SERVICE_ENTRY, serviceFile.getBytes(UTF8));
    }
    StringBuilder mf = new StringBuilder("Manifest-Version: 1.0\r\n");
    mainAttributes.forEach((k, v) -> mf.append(k).append(": ").append(v).append("\r\n"));
    mf.append("\r\n");
    TreeSet<String> dirs = new TreeSet<>(directories);
    for (String name : entries.keySet()) {
      for (int i = name.indexOf('/'); i >= 0; i = name.indexOf('/', i + 1)) {
        dirs.add(name.substring(0, i + 1));
      }
    }
    dirs.remove("META-INF/");
    Path jar = directory.resolve(fileName);
    try {
      Files.createDirectories(directory);
      try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
        put(out, "META-INF/", null);
        put(out, "META-INF/MANIFEST.MF", mf.toString().getBytes(UTF8));
        TreeMap<String, byte @Nullable []> all = new TreeMap<>();
        dirs.forEach(d -> all.put(d, null));
        entries.forEach(all::put);
        for (Map.Entry<String, byte @Nullable []> e : all.entrySet()) {
          put(out, e.getKey(), e.getValue());
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return jar;
  }

  private static void put(ZipOutputStream out, String name, byte @Nullable [] bytes)
      throws IOException {
    ZipEntry entry = new ZipEntry(name);
    entry.setTimeLocal(ENTRY_TIME);
    out.putNextEntry(entry);
    if (bytes != null) {
      out.write(bytes);
    }
    out.closeEntry();
  }

  /** The compiled classes of library and sample, relocated unless switched off. */
  private Map<String, byte[]> classes() {
    String catalog = catalogSource();
    Map<String, byte[]> compiled = COMPILED.computeIfAbsent(catalog, SamplePlugin::compile);
    Map<String, byte[]> result = new TreeMap<>();
    String from = LIBRARY_PACKAGE.replace('.', '/') + "/";
    String to = SHADED_LIBRARY_PACKAGE.replace('.', '/') + "/";
    Remapper remapper =
        new Remapper(Opcodes.ASM9) {
          @Override
          public String map(String internalName) {
            return internalName.startsWith(from)
                ? to + internalName.substring(from.length())
                : internalName;
          }
        };
    compiled.forEach((name, bytes) -> {
      if (!relocate) {
        result.put(name, bytes);
        return;
      }
      ClassReader reader = new ClassReader(bytes);
      ClassWriter writer = new ClassWriter(0);
      reader.accept(new ClassRemapper(writer, remapper), 0);
      result.put(remapper.map(reader.getClassName()) + ".class", writer.toByteArray());
    });
    return result;
  }

  private String catalogSource() {
    StringBuilder s = new StringBuilder();
    s.append("package ").append(BASE_PACKAGE).append(";\n\n");
    s.append("/** Generated by the test builder: what the sample checks report. */\n");
    s.append("final class Catalog {\n  private Catalog() {}\n\n");
    s.append("  static final String[][] CHECKS = {\n");
    for (CheckRow c : checks) {
      s.append("    {").append(literal(c.className())).append(", ").append(literal(c.id()));
      s.append(", ").append(literal(c.version())).append("},\n");
    }
    s.append("  };\n\n  static final String[][] DEFINITIONS = {\n");
    for (DefinitionRow d : definitions) {
      s.append("    {").append(literal(d.className())).append(", ").append(literal(d.id()));
      s.append(", ").append(literal(d.digest())).append(", ").append(literal(d.openPath()));
      s.append(", ").append(literal(Boolean.toString(d.plugin()))).append("},\n");
    }
    s.append("  };\n}\n");
    return s.toString();
  }

  private static String literal(String value) {
    return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  private static Map<String, byte[]> compile(String catalog) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) {
      throw new AssertionError("the sample plug-in needs a JDK with javax.tools (no JRE)");
    }
    Path work = null;
    try {
      work = Files.createTempDirectory("ofe-sample-build");
      Path library = work.resolve("library");
      Path classes = work.resolve("classes");
      Files.createDirectories(library);
      Files.createDirectories(classes);
      javac(compiler, javaFiles(sources().resolve("library/java")), List.of(), library);
      Path generated = work.resolve("src/" + BASE_PACKAGE.replace('.', '/') + "/Catalog.java");
      Files.createDirectories(generated.getParent());
      Files.writeString(generated, catalog, UTF8);
      List<Path> sampleSources = new ArrayList<>(javaFiles(sources().resolve("plugin/java")));
      sampleSources.add(generated);
      List<Path> classpath =
          List.of(
              library,
              location(Check.class),
              location(ArtifactRef.class),
              location(Nullable.class));
      javac(compiler, sampleSources, classpath, classes);
      Map<String, byte[]> result = new TreeMap<>();
      collect(library, result);
      collect(classes, result);
      return Map.copyOf(result);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      if (work != null) {
        Files2.deleteRecursively(work);
      }
    }
  }

  private static void javac(
      JavaCompiler compiler, List<Path> files, List<Path> classpath, Path out) {
    List<String> args = new ArrayList<>();
    args.addAll(List.of("--release", "21", "-proc:none", "-encoding", "UTF-8", "-nowarn"));
    args.addAll(List.of("-d", out.toString()));
    if (!classpath.isEmpty()) {
      args.add("-classpath");
      args.add(
          String.join(java.io.File.pathSeparator, classpath.stream().map(Path::toString).toList()));
    }
    files.forEach(f -> args.add(f.toString()));
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code = compiler.run(null, null, err, args.toArray(String[]::new));
    if (code != 0) {
      throw new AssertionError(
          "the sample plug-in does not compile:\n" + err.toString(StandardCharsets.UTF_8));
    }
  }

  private static List<Path> javaFiles(Path root) throws IOException {
    try (Stream<Path> files = Files.walk(root)) {
      return files.filter(p -> p.toString().endsWith(".java")).sorted().toList();
    }
  }

  private static void collect(Path root, Map<String, byte[]> into) throws IOException {
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
        String name = root.relativize(file).toString().replace('\\', '/');
        into.put(name, Files.readAllBytes(file));
      }
    }
  }

  private static Path location(Class<?> type) {
    try {
      return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The folder with the sample's sources ({@code src/test/sample}). */
  static Path sources() {
    String configured = System.getProperty("sample.sources");
    Path root = Path.of(configured == null ? "src/test/sample" : configured);
    if (!Files.isDirectory(root)) {
      throw new AssertionError("the sample plug-in sources are missing: " + root.toAbsolutePath());
    }
    return root;
  }

  private static byte[] read(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String toString() {
    return "SamplePlugin[" + fileName.toLowerCase(Locale.ROOT) + "]";
  }
}
