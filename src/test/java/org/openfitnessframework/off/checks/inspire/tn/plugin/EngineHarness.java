package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.definition.RecordCheck;
import org.openfitnessframework.off.core.definition.ReportContext;
import org.openfitnessframework.off.core.jose.InMemoryKeyLookup;
import org.openfitnessframework.off.core.jose.ReportVerifier;
import org.openfitnessframework.off.core.jose.VerifiedReport;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionRecord;
import org.openfitnessframework.off.core.model.EvidenceItem;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.ExecutionStatus;
import org.openfitnessframework.off.core.model.FitnessReport;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.core.value.TypedValue;
import org.openfitnessframework.off.engine.Checked;
import org.openfitnessframework.off.engine.EngineValidation;
import org.openfitnessframework.off.engine.OffEngine;
import org.openfitnessframework.off.engine.Problem;
import org.openfitnessframework.off.engine.config.IssuerConfig;
import org.openfitnessframework.off.engine.config.ReportIdGenerator;
import org.openfitnessframework.off.engine.evidence.EvidenceSettings;
import org.openfitnessframework.off.engine.evidence.EvidenceStore;
import org.openfitnessframework.off.engine.evidence.SizeLimits;
import org.openfitnessframework.off.engine.evidence.StoredEvidence;
import org.openfitnessframework.off.engine.execution.ExecutionSettings;
import org.openfitnessframework.off.engine.keys.GeneratedKey;
import org.openfitnessframework.off.engine.keys.KeyHistory;
import org.openfitnessframework.off.engine.keys.KeyStore;
import org.openfitnessframework.off.engine.keys.SigningKey;
import org.openfitnessframework.off.engine.order.Order;
import org.openfitnessframework.off.engine.order.OrderSnapshot;
import org.openfitnessframework.off.engine.order.OrderStatement;
import org.openfitnessframework.off.engine.order.SnapshotLocation;
import org.openfitnessframework.off.engine.registry.CheckRegistry;
import org.openfitnessframework.off.engine.registry.CheckSource;
import org.openfitnessframework.off.engine.registry.RegisteredCheck;
import org.openfitnessframework.off.engine.report.ArtifactDirectories;
import org.openfitnessframework.off.engine.report.AssessmentResult;
import org.openfitnessframework.off.engine.report.AssessmentSetup;
import org.openfitnessframework.off.engine.report.CheckConfiguration;

/**
 * Runs checks from a packaged plug-in JAR through the real engine (PROJ-3 AC-16, AC-17), the way an
 * OFE does: the JAR is copied into a fresh plug-in directory, the registry is loaded with {@code
 * off-engine-core}, and every assessment is a full, signed {@code assess} with a key generated at
 * test time, a fixed clock and fixed ids. The signed report is verified with off-core before the
 * records are returned.
 *
 * <p>A test states only its snapshot, statements, artifacts and the records it expects (AC-23):
 *
 * <pre>{@code
 * try (EngineHarness harness = EngineHarness.forPackagedJar()) {
 *   Assessed result = harness.assess(Assessment.of(Snapshot.text("a.txt", "…"), statement));
 *   assertThat(result.record(0).outcome()).isEqualTo(Outcome.PASSED);
 * }
 * }</pre>
 */
public final class EngineHarness implements AutoCloseable {

  /** The issuer of the harness's reports. */
  public static final String ISSUER = "https://example.org/ofe-test";

  /** The fixed time of every assessment. */
  public static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

  /** The default check timeout. */
  public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(1);

  /** The default parallelism: one check at a time, so that tests are deterministic. */
  public static final int DEFAULT_PARALLELISM = 1;

  private static final String EVIDENCE_BASE = ISSUER + "/evidence/";

  private final Path root;
  private final String jarName;
  private final CheckRegistry registry;
  private final SigningKey key;
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private int run;

  private EngineHarness(Path root, String jarName, CheckRegistry registry, SigningKey key) {
    this.root = root;
    this.jarName = jarName;
    this.registry = registry;
    this.key = key;
  }

  /**
   * A harness for this repository's packaged plug-in JAR ({@code plugin.jar}, set by the POM for
   * the integration tests).
   *
   * @return the harness
   * @throws AssertionError if the JAR is not packaged yet, or loading reports a problem
   */
  public static EngineHarness forPackagedJar() {
    String configured = System.getProperty("plugin.jar");
    if (configured == null || configured.isBlank()) {
      throw new AssertionError(
          "system property plugin.jar is not set: the engine harness runs as an integration test"
              + " (*IT) in ./mvnw verify, after the Maven phase package has built the plug-in JAR");
    }
    return forJar(Path.of(configured));
  }

  /**
   * A harness for a packaged plug-in JAR.
   *
   * @param jar the JAR
   * @return the harness
   * @throws AssertionError if the JAR does not exist (EC-9), or loading reports a problem
   */
  public static EngineHarness forJar(Path jar) {
    if (!Files.isRegularFile(jar)) {
      throw new AssertionError(
          "the plug-in JAR "
              + jar.toAbsolutePath()
              + " does not exist: it is built by the Maven phase package; run ./mvnw verify (or"
              + " ./mvnw package before running this test alone)");
    }
    Set<String> declared = ManifestConsistency.declaredChecks(PluginJar.read(jar));
    String jarName = String.valueOf(jar.getFileName());
    Path root;
    try {
      root = Files.createTempDirectory("ofe-harness");
      Path plugins = Files.createDirectories(root.resolve("plugins"));
      Files.copy(jar, plugins.resolve(jarName), StandardCopyOption.REPLACE_EXISTING);
      Checked<CheckRegistry> loaded = CheckRegistry.load(List.of(), plugins);
      if (!loaded.isOk()) {
        Files2.deleteRecursively(root);
        throw new AssertionError(
            "the engine refuses " + jarName + ": " + describe(loaded.problems()));
      }
      CheckRegistry registry = loaded.value();
      Set<String> registered = new TreeSet<>();
      for (RegisteredCheck check : registry.checks()) {
        registered.add(check.id());
        if (!check.source().equals(CheckSource.plugin(jarName))) {
          Files2.deleteRecursively(root);
          throw new AssertionError(
              "check "
                  + check.id()
                  + " is registered from "
                  + check.source()
                  + ", not plug-in "
                  + jarName);
        }
      }
      if (!registered.equals(new TreeSet<>(declared))) {
        Files2.deleteRecursively(root);
        throw new AssertionError(
            "the engine registered the checks "
                + registered
                + " from "
                + jarName
                + ", its plug-in manifest declares "
                + new TreeSet<>(declared)
                + " (are the plug-in's classes also on the test class path?)");
      }
      SigningKey key = generateKey(root.resolve("keys"));
      return new EngineHarness(root, jarName, registry, key);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static SigningKey generateKey(Path directory) throws IOException {
    Files.createDirectories(directory);
    Path file = directory.resolve("signing-key.json");
    KeyStore store = new KeyStore(Clock.fixed(NOW, ZoneOffset.UTC), new SecureRandom());
    Checked<GeneratedKey> generated = store.generate(ISSUER, file, KeyHistory.empty());
    if (!generated.isOk()) {
      throw new AssertionError("no signing key: " + describe(generated.problems()));
    }
    Checked<SigningKey> loaded = store.loadSigningKey(file, ISSUER);
    if (!loaded.isOk()) {
      throw new AssertionError("the signing key does not load: " + describe(loaded.problems()));
    }
    return loaded.value();
  }

  private static String describe(List<Problem> problems) {
    List<String> lines = new ArrayList<>();
    problems.forEach(p -> lines.add(p.code() + " " + p.source() + ": " + p.message()));
    return String.join("; ", lines);
  }

  /**
   * The registered checks.
   *
   * @return the registry
   */
  public CheckRegistry registry() {
    return registry;
  }

  /**
   * The JAR's file name, as in the registered source "plug-in {@code <name>}".
   *
   * @return the name
   */
  public String jarName() {
    return jarName;
  }

  /**
   * Assesses through the engine and verifies the signed report.
   *
   * @param assessment what to assess
   * @return the records and the evidence
   * @throws AssertionError if the engine refuses the order or the report does not verify
   */
  public Assessed assess(Assessment assessment) {
    Path job = root.resolve("run-" + ++run);
    try {
      Files.createDirectories(job);
      Path snapshot = assessment.snapshot().materialize(job.resolve("snapshot"));
      ArtifactDirectories artifacts = artifacts(assessment, job.resolve("artifacts"));
      Path work = Files.createDirectories(job.resolve("work"));
      Path evidence = Files.createDirectories(job.resolve("evidence"));
      AtomicLong counter = new AtomicLong();
      ReportIdGenerator ids =
          () -> {
            long n = counter.incrementAndGet();
            return new UUID(0x0190000000007000L | n, 0x8000000000000000L | n);
          };
      AssessmentSetup setup =
          new AssessmentSetup(
              registry,
              new ExecutionSettings(
                  assessment.parallelism() > 0 ? assessment.parallelism() : DEFAULT_PARALLELISM,
                  Objects.requireNonNullElse(assessment.checkTimeout(), DEFAULT_TIMEOUT)),
              new IssuerConfig(
                  ISSUER, IssuerConfig.defaultReportIdBase(ISSUER), ISSUER, null, key.file(), null),
              key,
              checkConfiguration(assessment, job),
              artifacts,
              clock,
              ids,
              work,
              new EvidenceSettings(EVIDENCE_BASE, SizeLimits.defaults()),
              new EvidenceStore(evidence));
      List<OrderStatement> statements = new ArrayList<>();
      for (int i = 0; i < assessment.statements().size(); i++) {
        Statement s = assessment.statements().get(i);
        statements.add(new OrderStatement("s" + (i + 1), s.definition(), s.parameters()));
      }
      Order order =
          new Order(
              new OrderSnapshot(
                  null,
                  ISSUER + "/assets/sample",
                  ISSUER + "/representations/sample",
                  ISSUER + "/snapshots/sample",
                  new SnapshotLocation.Local(snapshot),
                  null),
              null,
              statements,
              null);
      EngineValidation<AssessmentResult> result = OffEngine.create(setup).assess(order);
      if (!result.isValid()) {
        throw new AssertionError("the engine refuses the order: " + result.violations());
      }
      return verify(result.value());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      Files2.deleteRecursively(job);
    }
  }

  /**
   * The OFE's check configuration file ({@code id} and {@code checks} by check id), written from
   * the assessment's entries and loaded as an OFE does.
   */
  private @Nullable CheckConfiguration checkConfiguration(Assessment assessment, Path job)
      throws IOException {
    if (assessment.checkConfiguration().isEmpty()) {
      return null;
    }
    StringBuilder json = new StringBuilder("{\"id\": \"" + ISSUER + "/check-configuration\",");
    json.append(" \"checks\": {");
    int i = 0;
    for (Map.Entry<String, String> e :
        new java.util.TreeMap<>(assessment.checkConfiguration()).entrySet()) {
      json.append(i++ == 0 ? "" : ", ")
          .append('"')
          .append(e.getKey())
          .append("\": ")
          .append(e.getValue());
    }
    json.append("}}");
    Path file = job.resolve("check-configuration.json");
    Files.writeString(file, json, StandardCharsets.UTF_8);
    Checked<CheckConfiguration> loaded = CheckConfiguration.load(file, "harness", registry);
    if (!loaded.isOk()) {
      throw new AssertionError(
          "the check configuration is refused: " + describe(loaded.problems()));
    }
    return loaded.value();
  }

  private static ArtifactDirectories artifacts(Assessment assessment, Path directory)
      throws IOException {
    List<Path> directories = new ArrayList<>();
    if (assessment.artifactDirectory() != null) {
      directories.add(assessment.artifactDirectory());
    }
    if (!assessment.artifacts().isEmpty()) {
      Files.createDirectories(directory);
      List<Object> entries = new ArrayList<>();
      int i = 0;
      for (Artifact artifact : assessment.artifacts()) {
        String name = "artifact-" + ++i + ".bin";
        Files.write(directory.resolve(name), artifact.bytes());
        Map<String, Object> digest = new LinkedHashMap<>();
        digest.put("algorithm", "sha-256");
        digest.put("value", artifact.ref().digest().value());
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", artifact.id());
        entry.put("digest", digest);
        entry.put("path", name);
        entries.add(entry);
      }
      Files.writeString(
          directory.resolve("artifacts.json"),
          Json.write(Map.of("artifacts", entries)),
          StandardCharsets.UTF_8);
      directories.add(directory);
    }
    if (directories.isEmpty()) {
      return ArtifactDirectories.none();
    }
    Checked<ArtifactDirectories> opened = ArtifactDirectories.open(directories, "harness");
    if (!opened.isOk()) {
      throw new AssertionError(
          "the artifact directories are refused: " + describe(opened.problems()));
    }
    return opened.value();
  }

  private Assessed verify(AssessmentResult result) throws IOException {
    Validation<VerifiedReport> verified =
        ReportVerifier.verify(
            result.report().jws(), InMemoryKeyLookup.of(ISSUER, key.kid(), key.publicKey()));
    if (!verified.isValid()) {
      throw new AssertionError("the signed report does not verify: " + verified.violations());
    }
    if (!verified.value().credential().equals(result.report().credential())) {
      throw new AssertionError("the verified report differs from the issued one");
    }
    FitnessReport body = verified.value().credential().offReport();
    ReportContext context = ReportContext.of(body);
    Map<String, EvidenceItem> items = new HashMap<>();
    body.evidence().forEach(item -> items.put(item.id(), item));
    Map<String, StoredEvidence> stored = new HashMap<>();
    result.evidence().forEach(e -> stored.put(e.digest().value(), e));
    List<RecordResult> records = new ArrayList<>();
    for (AssertionRecord record : body.assertions()) {
      RecordCheck check = registry.definitionsWithPlugins().checkRecord(record, context);
      if (check instanceof RecordCheck.Excluded excluded) {
        throw new AssertionError(
            "record " + record.id() + " fails off-core's record checks: " + excluded.problems());
      }
      List<Evidence> evidence = new ArrayList<>();
      for (String id : record.evidence()) {
        EvidenceItem item = items.get(id);
        StoredEvidence file = item == null ? null : stored.get(item.resource().digest().value());
        if (item == null || file == null) {
          throw new AssertionError(
              "record " + record.id() + " names evidence " + id + " that was not stored");
        }
        byte[] bytes = Files.readAllBytes(file.path());
        if (!Digests.sha256(bytes).equals(item.resource().digest())) {
          throw new AssertionError("evidence " + id + " does not match its digest");
        }
        evidence.add(new Evidence(id, item.mediaType(), item.role(), item.description(), bytes));
      }
      TestResultView result1 = TestResultView.of(record);
      records.add(
          new RecordResult(
              record.id(),
              record.definition(),
              result1.outcome(),
              result1.reason(),
              record.executionStatus(),
              record.value(),
              record.details(),
              record.limitations(),
              evidence));
    }
    return new Assessed(records, verified.value().payloadBytes());
  }

  /** The test result of a record, if it is a test. */
  private record TestResultView(@Nullable Outcome outcome, @Nullable ResultReason reason) {
    static TestResultView of(AssertionRecord record) {
      return record.result() == null
          ? new TestResultView(null, null)
          : new TestResultView(record.result().outcome(), record.result().reason());
    }
  }

  @Override
  public void close() {
    Files2.deleteRecursively(root);
  }

  // ---- what a test states -------------------------------------------------------------------

  /** The snapshot of an assessment. */
  public sealed interface Snapshot {

    /**
     * Puts the snapshot into the job folder.
     *
     * @param target a path that does not exist yet
     * @return the snapshot root to hand to the engine
     * @throws IOException if copying fails
     */
    Path materialize(Path target) throws IOException;

    /**
     * A single file.
     *
     * @param file the file
     * @return the snapshot
     */
    static Snapshot file(Path file) {
      return new FileSnapshot(file);
    }

    /**
     * A single file with the given text, written by the harness.
     *
     * @param name the file name
     * @param content the UTF-8 text
     * @return the snapshot
     */
    static Snapshot text(String name, String content) {
      return new TextSnapshot(name, content);
    }

    /**
     * A directory snapshot with exactly the files the check may read.
     *
     * @param root the directory
     * @param files the files, relative with {@code /}
     * @return the snapshot
     */
    static Snapshot directory(Path root, String... files) {
      return new DirectorySnapshot(root, List.of(files));
    }

    /**
     * A directory used where it is, without a copy (PROJ-10: the design-target dataset is too large
     * to copy). The engine binds every file in it, so it must hold exactly the snapshot's files;
     * the harness never deletes it.
     *
     * @param root the directory
     * @return the snapshot
     */
    static Snapshot inPlace(Path root) {
      return new InPlaceSnapshot(root);
    }
  }

  /** A directory snapshot used in place. */
  private record InPlaceSnapshot(Path root) implements Snapshot {
    @Override
    public Path materialize(Path target) {
      return root;
    }
  }

  /** A single-file snapshot. */
  private record FileSnapshot(Path file) implements Snapshot {
    @Override
    public Path materialize(Path target) throws IOException {
      Files.createDirectories(target);
      return Files.copy(file, target.resolve(String.valueOf(file.getFileName())));
    }
  }

  /** A single-file snapshot from text. */
  private record TextSnapshot(String name, String content) implements Snapshot {
    @Override
    public Path materialize(Path target) throws IOException {
      Files.createDirectories(target);
      return Files.writeString(target.resolve(name), content, StandardCharsets.UTF_8);
    }
  }

  /** A directory snapshot: only the listed files are copied, so the engine binds exactly them. */
  private record DirectorySnapshot(Path root, List<String> files) implements Snapshot {
    @Override
    public Path materialize(Path target) throws IOException {
      Path dir = Files.createDirectories(target.resolve("data"));
      for (String file : files) {
        Path to = dir.resolve(file);
        Files.createDirectories(Objects.requireNonNull(to.getParent()));
        Files.copy(root.resolve(file), to);
      }
      return dir;
    }
  }

  /**
   * One statement: a definition and its parameters.
   *
   * @param definition the exact definition reference
   * @param parameters the parameters
   */
  public record Statement(ArtifactRef definition, JsonObject parameters) {

    /**
     * A statement with parameters given as JSON text.
     *
     * @param definition the definition
     * @param parametersJson the parameters, a JSON object
     * @return the statement
     */
    public static Statement of(ArtifactRef definition, String parametersJson) {
      Validation<JsonValue> json = OffJson.parse(parametersJson.getBytes(StandardCharsets.UTF_8));
      if (!json.isValid() || !(json.value() instanceof JsonObject o)) {
        throw new IllegalArgumentException("parameters must be a JSON object");
      }
      return new Statement(definition, o);
    }

    /**
     * A statement without parameters.
     *
     * @param definition the definition
     * @return the statement
     */
    public static Statement of(ArtifactRef definition) {
      return new Statement(definition, new JsonObject(Map.of()));
    }
  }

  /** A pinned artifact the harness puts into an artifact directory with {@code artifacts.json}. */
  public static final class Artifact {

    private final String id;
    private final byte[] bytes;

    /**
     * An artifact.
     *
     * @param id the artifact id, an absolute URI
     * @param bytes the bytes
     */
    public Artifact(String id, byte[] bytes) {
      this.id = Objects.requireNonNull(id, "id");
      this.bytes = bytes.clone();
    }

    /**
     * An artifact with UTF-8 text.
     *
     * @param id the id
     * @param text the text
     * @return the artifact
     */
    public static Artifact text(String id, String text) {
      return new Artifact(id, text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The artifact id.
     *
     * @return the id
     */
    public String id() {
      return id;
    }

    /**
     * The bytes.
     *
     * @return a copy
     */
    public byte[] bytes() {
      return bytes.clone();
    }

    /**
     * The artifact's reference.
     *
     * @return id and SHA-256 of the bytes
     */
    public ArtifactRef ref() {
      return new ArtifactRef(id, Digests.sha256(bytes));
    }

    /**
     * The reference as JSON text, for statement parameters.
     *
     * @return the JSON object text
     */
    public String refJson() {
      return "{\"id\":\""
          + id
          + "\",\"digest\":{\"algorithm\":\"sha-256\",\"value\":\""
          + ref().digest().value()
          + "\"}}";
    }

    @Override
    public String toString() {
      return "Artifact[" + id + "]";
    }
  }

  /**
   * One assessment: snapshot, statements, artifacts and an optional check timeout.
   *
   * @param snapshot the snapshot
   * @param statements the statements, in order
   * @param artifacts artifacts the harness puts into a fresh artifact directory
   * @param artifactDirectory an existing artifact directory with {@code artifacts.json}, or {@code
   *     null}
   * @param checkTimeout the check timeout, or {@code null} for {@link #DEFAULT_TIMEOUT}
   * @param checkConfiguration the OFE's check configuration: per check id a JSON object text; empty
   *     for none
   * @param parallelism how many checks run at once, or 0 for {@link #DEFAULT_PARALLELISM}
   */
  public record Assessment(
      Snapshot snapshot,
      List<Statement> statements,
      List<Artifact> artifacts,
      @Nullable Path artifactDirectory,
      @Nullable Duration checkTimeout,
      Map<String, String> checkConfiguration,
      int parallelism) {

    /** Copies the lists. */
    public Assessment {
      statements = List.copyOf(statements);
      artifacts = List.copyOf(artifacts);
      checkConfiguration = Map.copyOf(checkConfiguration);
    }

    /**
     * An assessment of statements on a snapshot.
     *
     * @param snapshot the snapshot
     * @param statements the statements
     * @return the assessment
     */
    public static Assessment of(Snapshot snapshot, Statement... statements) {
      return new Assessment(snapshot, List.of(statements), List.of(), null, null, Map.of(), 0);
    }

    /**
     * The same assessment with artifacts.
     *
     * @param list the artifacts
     * @return the assessment
     */
    public Assessment withArtifacts(Artifact... list) {
      return new Assessment(
          snapshot,
          statements,
          List.of(list),
          artifactDirectory,
          checkTimeout,
          checkConfiguration,
          parallelism);
    }

    /**
     * The same assessment with an existing artifact directory.
     *
     * @param directory the directory with {@code artifacts.json}
     * @return the assessment
     */
    public Assessment withArtifactDirectory(Path directory) {
      return new Assessment(
          snapshot,
          statements,
          artifacts,
          directory,
          checkTimeout,
          checkConfiguration,
          parallelism);
    }

    /**
     * The same assessment with a check timeout.
     *
     * @param timeout the timeout
     * @return the assessment
     */
    public Assessment withCheckTimeout(Duration timeout) {
      return new Assessment(
          snapshot,
          statements,
          artifacts,
          artifactDirectory,
          timeout,
          checkConfiguration,
          parallelism);
    }

    /**
     * The same assessment with a check configuration entry for one check.
     *
     * @param checkId the check id
     * @param json the entry, a JSON object text
     * @return the assessment
     */
    public Assessment withCheckConfiguration(String checkId, String json) {
      Map<String, String> entries = new LinkedHashMap<>(checkConfiguration);
      entries.put(checkId, json);
      return new Assessment(
          snapshot, statements, artifacts, artifactDirectory, checkTimeout, entries, parallelism);
    }

    /**
     * The same assessment with a parallelism (PROJ-10: the OFE's default, the number of CPUs).
     *
     * @param checks how many checks run at once, at least 1
     * @return the assessment
     */
    public Assessment withParallelism(int checks) {
      if (checks < 1) {
        throw new IllegalArgumentException("parallelism must be at least 1");
      }
      return new Assessment(
          snapshot,
          statements,
          artifacts,
          artifactDirectory,
          checkTimeout,
          checkConfiguration,
          checks);
    }
  }

  // ---- what the harness returns -------------------------------------------------------------

  /** The verified result of one assessment. */
  public static final class Assessed {

    private final List<RecordResult> records;
    private final byte[] payload;

    Assessed(List<RecordResult> records, byte[] payload) {
      this.records = List.copyOf(records);
      this.payload = payload.clone();
    }

    /**
     * One record per statement, in statement order.
     *
     * @return the records
     */
    public List<RecordResult> records() {
      return records;
    }

    /**
     * The record of a statement.
     *
     * @param index the position of the statement
     * @return the record
     */
    public RecordResult record(int index) {
      return records.get(index);
    }

    /**
     * The report payload: the credential without the signature (AC-22).
     *
     * @return a copy of the bytes
     */
    public byte[] payload() {
      return payload.clone();
    }

    @Override
    public String toString() {
      return "Assessed" + records;
    }
  }

  /**
   * The record of one statement.
   *
   * @param id the record id ({@code s1}, {@code s2}, …)
   * @param definition the definition
   * @param outcome the EARL outcome of a test, else {@code null}
   * @param reason the reason of {@code earl:cantTell}, else {@code null}
   * @param status the execution status of a measurement, else {@code null}
   * @param value the value of a measurement, else {@code null}
   * @param details the details, or {@code null}
   * @param limitations the limitations
   * @param evidence the evidence files of the record with their stored bytes
   */
  public record RecordResult(
      String id,
      ArtifactRef definition,
      @Nullable Outcome outcome,
      @Nullable ResultReason reason,
      @Nullable ExecutionStatus status,
      @Nullable TypedValue value,
      @Nullable JsonObject details,
      List<String> limitations,
      List<Evidence> evidence) {

    /** Copies the lists. */
    public RecordResult {
      limitations = List.copyOf(limitations);
      evidence = List.copyOf(evidence);
    }

    /**
     * The codes of the limitations, e.g. {@code CHECK_TIMEOUT}: the text before the first colon.
     *
     * @return the codes
     */
    public List<String> limitationCodes() {
      return limitations.stream()
          .map(l -> l.contains(":") ? l.substring(0, l.indexOf(':')) : l)
          .toList();
    }
  }

  /** One stored evidence file of a record. */
  public static final class Evidence {

    private final String id;
    private final String mediaType;
    private final EvidenceRole role;
    private final @Nullable String description;
    private final byte[] bytes;

    /**
     * One evidence file of a record, e.g. of a report issued by {@code ofe serve} (PROJ-15).
     *
     * @param id the evidence item id
     * @param mediaType the media type
     * @param role the role
     * @param description the description, or {@code null}
     * @param bytes the stored bytes
     */
    public Evidence(
        String id,
        String mediaType,
        EvidenceRole role,
        @Nullable String description,
        byte[] bytes) {
      this.id = id;
      this.mediaType = mediaType;
      this.role = role;
      this.description = description;
      this.bytes = bytes.clone();
    }

    /**
     * The evidence item id.
     *
     * @return the id
     */
    public String id() {
      return id;
    }

    /**
     * The media type.
     *
     * @return the media type
     */
    public String mediaType() {
      return mediaType;
    }

    /**
     * The role.
     *
     * @return the role
     */
    public EvidenceRole role() {
      return role;
    }

    /**
     * The description.
     *
     * @return the description, or {@code null}
     */
    public @Nullable String description() {
      return description;
    }

    /**
     * The stored bytes.
     *
     * @return a copy
     */
    public byte[] bytes() {
      return bytes.clone();
    }

    /**
     * The bytes as UTF-8 text.
     *
     * @return the text
     */
    public String text() {
      return new String(bytes, StandardCharsets.UTF_8);
    }

    @Override
    public String toString() {
      return "Evidence[" + id + ", " + mediaType + ", " + bytes.length + " bytes]";
    }
  }
}
