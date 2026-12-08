package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.evidence.CheckSettings;
import org.openfitnessframework.off.checks.inspire.tn.evidence.FileProblems;
import org.openfitnessframework.off.checks.inspire.tn.evidence.Findings;
import org.openfitnessframework.off.checks.inspire.tn.evidence.JsonOut;
import org.openfitnessframework.off.checks.inspire.tn.evidence.PathNamespaces;
import org.openfitnessframework.off.checks.inspire.tn.gml.ElementPath;
import org.openfitnessframework.off.checks.inspire.tn.gml.FileOutcome;
import org.openfitnessframework.off.checks.inspire.tn.gml.HardenedXml;
import org.openfitnessframework.off.checks.inspire.tn.gml.PropertyElement;
import org.openfitnessframework.off.checks.inspire.tn.gml.PropertyReader;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReadingProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.SnapshotFiles;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.ExecutionStatus;
import org.openfitnessframework.off.core.value.TypedValue;
import org.openfitnessframework.off.core.value.ValueType;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;
import org.openfitnessframework.off.engine.spi.EvidenceFile;

/**
 * One run of the codelist conformance check: check configuration, bindings, codelist snapshots,
 * every file, value and evidence.
 *
 * <p>Order (AC-13, AC-14): an invalid check configuration ({@code CHECK_CONFIGURATION_INVALID}),
 * overlapping bindings ({@code CHECK_PARAMETERS_INVALID}) or an unavailable or invalid snapshot
 * ({@code CODELIST_UNAVAILABLE}, {@code CODELIST_INVALID}, first binding first) give {@code error}
 * without reading the data; after reading, any file {@code NOT_READ} or {@code INCOMPLETE} gives
 * {@code inconclusive} ({@code FILE_NOT_ASSESSABLE}); no counted value gives {@code inapplicable};
 * otherwise {@code completed} with the truncated share. The code is the record's only limitation
 * and is in the evidence, which is always written.
 */
public final class CodelistConformance {

  /** The file name of the evidence in the output directory. */
  public static final String EVIDENCE_FILE = "codelist-conformance.json";

  /** The unit of the value. */
  public static final String UNITLESS = "http://qudt.org/vocab/unit/UNITLESS";

  /** The limitation of an invalid check configuration. */
  public static final String CHECK_CONFIGURATION_INVALID = "CHECK_CONFIGURATION_INVALID";

  /** The limitation of overlapping bindings. */
  public static final String CHECK_PARAMETERS_INVALID = "CHECK_PARAMETERS_INVALID";

  /** The limitation of a snapshot that is not available. */
  public static final String CODELIST_UNAVAILABLE = "CODELIST_UNAVAILABLE";

  /** The limitation of a snapshot that cannot be read. */
  public static final String CODELIST_INVALID = "CODELIST_INVALID";

  /** The limitation of files that could not be read completely. */
  public static final String FILE_NOT_ASSESSABLE = "FILE_NOT_ASSESSABLE";

  /** The decimal places of the value. */
  static final int SCALE = 12;

  private final String definition;

  /**
   * A run for a definition.
   *
   * @param definition the definition id written into the evidence
   */
  public CodelistConformance(String definition) {
    this.definition = definition;
  }

  /** The codes of the findings. */
  enum Code {
    CODE_NOT_IN_CODELIST,
    CODE_RETIRED,
    CODE_SUPERSEDED,
    CODE_EXTENSION,
    CODE_VOID,
    CODE_NOT_A_REFERENCE
  }

  /** The counts of one binding. */
  static final class Counts {
    long boundProperties;
    long valid;
    long invalid;
    long notInCodelist;
    long retiredOrSuperseded;
    long extension;
    long voidValues;
    long notAReference;

    long counted() {
      return valid + invalid;
    }

    void count(Counting counting) {
      switch (counting) {
        case VALID -> valid++;
        case INVALID -> invalid++;
        case EXCLUDED -> {
          // neither numerator nor denominator
        }
      }
    }
  }

  /** One file line of the evidence. */
  private record FileLine(
      String file, FileOutcome outcome, long boundProperties, @Nullable String problem) {}

  /** What went wrong before reading, for the evidence. */
  private record Problem(
      String code,
      @Nullable String member,
      int binding,
      int otherBinding,
      @Nullable String detail) {}

  /**
   * Runs the check.
   *
   * @param context the check context
   * @return the result
   * @throws InterruptedException if the deadline passed (the thread was interrupted)
   * @throws IOException if the evidence cannot be written
   */
  public CheckResult run(CheckContext context) throws InterruptedException, IOException {
    List<Binding> bindings = Bindings.read(context.parameters());
    Report report = new Report(bindings);

    CheckSettings.Read read = CheckSettings.read(context.checkConfiguration().orElse(null));
    CheckSettings settings = read.settings();
    if (settings == null) {
      report.problem = new Problem(CHECK_CONFIGURATION_INVALID, read.invalidMember(), -1, -1, null);
      return error(context, report);
    }
    report.settings = settings;

    int[] overlap = Bindings.firstOverlap(bindings);
    if (overlap != null) {
      report.problem = new Problem(CHECK_PARAMETERS_INVALID, null, overlap[0], overlap[1], null);
      return error(context, report);
    }

    Map<ArtifactRef, Codelist> loaded = new HashMap<>();
    for (int i = 0; i < bindings.size(); i++) {
      ArtifactRef ref = bindings.get(i).codelist();
      Codelist codelist = loaded.get(ref);
      if (codelist == null) {
        Optional<byte[]> bytes = context.artifact(ref);
        if (bytes.isEmpty()) {
          report.problem = new Problem(CODELIST_UNAVAILABLE, null, i, -1, null);
          return error(context, report);
        }
        Codelist.Read snapshot = Codelist.read(bytes.get());
        codelist = snapshot.codelist();
        if (codelist == null) {
          report.problem = new Problem(CODELIST_INVALID, null, i, -1, snapshot.detail());
          return error(context, report);
        }
        loaded.put(ref, codelist);
      }
      report.codelists.set(i, codelist);
    }

    Findings findings = new Findings(settings.maxErrorGroups(), settings.maxOccurrencesPerGroup());
    report.findings = findings;
    Set<QName> names = new LinkedHashSet<>();
    for (Binding b : bindings) {
      names.add(b.property());
    }
    PropertyReader reader = PropertyReader.create(names);
    SnapshotFiles files = SnapshotFiles.of(context);
    List<String> paths = files.paths();
    for (int i = 0; i < paths.size(); i++) {
      report.files.add(readFile(reader, files, report, findings, i, paths.get(i)));
    }

    long counted = report.counted();
    long valid = report.valid();
    if (report.files.stream()
        .anyMatch(
            f -> f.outcome() == FileOutcome.NOT_READ || f.outcome() == FileOutcome.INCOMPLETE)) {
      report.limitation = FILE_NOT_ASSESSABLE;
      write(context, report);
      return CheckResult.measurement(ExecutionStatus.INCONCLUSIVE)
          .withDetails(details(counted, valid))
          .withLimitations(List.of(FILE_NOT_ASSESSABLE))
          .withEvidence(List.of(evidenceFile()));
    }
    write(context, report);
    if (counted == 0) {
      return CheckResult.measurement(ExecutionStatus.INAPPLICABLE)
          .withDetails(details(counted, valid))
          .withEvidence(List.of(evidenceFile()));
    }
    TypedValue value = new TypedValue(ValueType.DECIMAL, ratio(valid, counted), UNITLESS);
    return CheckResult.completed(value)
        .withDetails(details(counted, valid))
        .withEvidence(List.of(evidenceFile()));
  }

  private static FileLine readFile(
      PropertyReader reader,
      SnapshotFiles files,
      Report report,
      Findings findings,
      int index,
      String path)
      throws InterruptedException {
    long[] bound = new long[1];
    HardenedXml.Result result =
        reader.read(
            files,
            path,
            (element, source) -> {
              int b = report.bindingOf(element);
              if (b >= 0) {
                bound[0]++;
                classify(report, findings, b, element, index, source);
              }
            });
    ReadingProblem problem = result.problem();
    if (problem != null) {
      findings.add(
          problem.code().name(),
          FileProblems.message(problem),
          index,
          path,
          problem.line(),
          problem.column(),
          () -> null);
    }
    return new FileLine(
        path, result.outcome(), bound[0], problem == null ? null : problem.code().name());
  }

  private static void classify(
      Report report,
      Findings findings,
      int b,
      PropertyElement element,
      int fileIndex,
      PropertyReader.PathSource source) {
    Binding binding = report.bindings.get(b);
    Codelist codelist = report.codelist(b);
    Counts counts = report.counts.get(b);
    counts.boundProperties++;
    String code = element.trimmedHref();
    Code finding;
    String message;
    if (code != null) {
      String status = codelist.status(code);
      if (Codelist.VALID.equals(status)) {
        counts.valid++;
        return;
      } else if (Codelist.RETIRED.equals(status)) {
        counts.invalid++;
        counts.retiredOrSuperseded++;
        finding = Code.CODE_RETIRED;
        message = Messages.retired(code, codelist);
      } else if (Codelist.SUPERSEDED.equals(status)) {
        counts.invalid++;
        counts.retiredOrSuperseded++;
        finding = Code.CODE_SUPERSEDED;
        message = Messages.superseded(code, codelist);
      } else if (status == null && codelist.extensible()) {
        counts.extension++;
        counts.count(binding.extensionValues());
        finding = Code.CODE_EXTENSION;
        message = Messages.extension(code, codelist);
      } else {
        counts.invalid++;
        counts.notInCodelist++;
        finding = Code.CODE_NOT_IN_CODELIST;
        message = Messages.notInCodelist(code, codelist);
      }
    } else if (element.isVoid()) {
      counts.voidValues++;
      counts.count(binding.voidValues());
      finding = Code.CODE_VOID;
      message = Messages.voidValue(element.nilReason());
    } else {
      counts.invalid++;
      counts.notAReference++;
      finding = Code.CODE_NOT_A_REFERENCE;
      message = Messages.notAReference();
    }
    findings.add(
        finding.name(),
        message,
        fileIndex,
        element.file(),
        element.line(),
        element.column(),
        source::path);
  }

  /**
   * The share, truncated downward to 12 decimal places, without trailing zeros.
   *
   * @param valid the numerator
   * @param counted the denominator, at least 1
   * @return the value as text
   */
  static String ratio(long valid, long counted) {
    BigDecimal value =
        BigDecimal.valueOf(valid).divide(BigDecimal.valueOf(counted), SCALE, RoundingMode.DOWN);
    return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
  }

  private static JsonObject details(long counted, long valid) {
    Map<String, JsonValue> details = new LinkedHashMap<>();
    details.put("countedValues", new JsonString(Long.toString(counted)));
    details.put("validValues", new JsonString(Long.toString(valid)));
    return new JsonObject(details);
  }

  private CheckResult error(CheckContext context, Report report) throws IOException {
    Problem problem = report.problem;
    String code = problem == null ? CHECK_PARAMETERS_INVALID : problem.code();
    report.limitation = code;
    write(context, report);
    return CheckResult.measurement(ExecutionStatus.ERROR)
        .withDetails(details(0, 0))
        .withLimitations(List.of(code))
        .withEvidence(List.of(evidenceFile()));
  }

  private static EvidenceFile evidenceFile() {
    return new EvidenceFile(
        EVIDENCE_FILE,
        "application/json",
        EvidenceRole.LOG,
        "Codelist conformance: bindings, counts, files and grouped findings");
  }

  // ---- report and evidence ---------------------------------------------------------------

  /** What the evidence reports. */
  private static final class Report {
    final List<Binding> bindings;
    final List<@Nullable Codelist> codelists = new ArrayList<>();
    final List<Counts> counts = new ArrayList<>();
    final Map<QName, List<Integer>> byProperty = new HashMap<>();
    @Nullable CheckSettings settings;
    @Nullable Problem problem;
    @Nullable String limitation;
    @Nullable Findings findings;
    final List<FileLine> files = new ArrayList<>();

    Report(List<Binding> bindings) {
      this.bindings = bindings;
      for (int i = 0; i < bindings.size(); i++) {
        codelists.add(null);
        counts.add(new Counts());
        byProperty.computeIfAbsent(bindings.get(i).property(), k -> new ArrayList<>()).add(i);
      }
    }

    Codelist codelist(int binding) {
      Codelist c = codelists.get(binding);
      if (c == null) {
        throw new IllegalStateException("the codelist of a binding was not read");
      }
      return c;
    }

    /** The binding of an element, or -1 if none binds it (bindings never overlap). */
    int bindingOf(PropertyElement element) {
      List<Integer> candidates = byProperty.get(element.element());
      if (candidates != null) {
        for (int i : candidates) {
          if (bindings.get(i).binds(element.parentObject())) {
            return i;
          }
        }
      }
      return -1;
    }

    long counted() {
      return counts.stream().mapToLong(Counts::counted).sum();
    }

    long valid() {
      return counts.stream().mapToLong(c -> c.valid).sum();
    }

    long invalid() {
      return counts.stream().mapToLong(c -> c.invalid).sum();
    }

    long boundProperties() {
      return counts.stream().mapToLong(c -> c.boundProperties).sum();
    }

    long files(FileOutcome outcome) {
      return files.stream().filter(f -> f.outcome() == outcome).count();
    }
  }

  private void write(CheckContext context, Report report) throws IOException {
    Files.createDirectories(context.outputDirectory());
    try (Writer w =
        new BufferedWriter(
            new OutputStreamWriter(
                Files.newOutputStream(context.outputDirectory().resolve(EVIDENCE_FILE)),
                StandardCharsets.UTF_8))) {
      write(new JsonOut(w), report);
    }
  }

  private void write(JsonOut out, Report report) throws IOException {
    Findings findings = report.findings;
    PathNamespaces namespaces = new PathNamespaces();
    List<List<String>> renderedPaths = new ArrayList<>();
    if (findings != null) {
      for (Findings.Group g : findings.groups()) {
        List<String> rendered = new ArrayList<>();
        for (Findings.Occurrence o : g.occurrences()) {
          ElementPath path = o.path();
          rendered.add(path == null ? "" : namespaces.render(path));
        }
        renderedPaths.add(rendered);
      }
    }

    out.beginObject();
    out.member("definition", definition);
    CheckSettings settings = report.settings;
    if (settings != null) {
      out.name("checkConfiguration").beginObject();
      out.member(CheckSettings.MAX_ERROR_GROUPS, settings.maxErrorGroups());
      out.member(CheckSettings.MAX_OCCURRENCES_PER_GROUP, settings.maxOccurrencesPerGroup());
      out.endObject();
    }
    String limitation = report.limitation;
    if (limitation != null) {
      out.member("limitation", limitation);
    }
    Problem problem = report.problem;
    if (problem != null) {
      writeProblem(out, problem);
    }
    out.name("bindings").beginArray();
    for (int i = 0; i < report.bindings.size(); i++) {
      writeBinding(out, report.bindings.get(i), report.codelists.get(i), report.counts.get(i));
    }
    out.endArray();
    out.name("counts").beginObject();
    out.member("files", report.files.size());
    out.member("read", report.files(FileOutcome.READ));
    out.member("incomplete", report.files(FileOutcome.INCOMPLETE));
    out.member("notRead", report.files(FileOutcome.NOT_READ));
    out.member("notGml32", report.files(FileOutcome.NOT_GML_32));
    out.member("boundProperties", report.boundProperties());
    out.member("countedValues", report.counted());
    out.member("validValues", report.valid());
    out.member("invalidValues", report.invalid());
    out.member("groups", findings == null ? 0 : findings.groups().size());
    out.member("groupsOmitted", findings == null ? 0 : findings.groupsOmitted());
    out.member("truncated", findings != null && findings.truncated());
    out.endObject();
    out.name("files").beginArray();
    for (FileLine f : report.files) {
      out.beginObject();
      out.member("file", f.file());
      out.member("outcome", f.outcome().name());
      out.member("boundProperties", f.boundProperties());
      String code = f.problem();
      if (code != null) {
        out.member("problem", code);
      }
      out.endObject();
    }
    out.endArray();
    out.name("namespaces").beginObject();
    for (Map.Entry<String, String> e : namespaces.map().entrySet()) {
      out.member(e.getKey(), e.getValue());
    }
    out.endObject();
    out.name("groups").beginArray();
    if (findings != null) {
      int gi = 0;
      for (Findings.Group g : findings.groups()) {
        List<String> rendered = renderedPaths.get(gi++);
        out.beginObject();
        out.member("code", g.code());
        out.member("message", g.message());
        out.member("count", g.count());
        out.member("files", g.files());
        out.name("occurrences").beginArray();
        for (int oi = 0; oi < g.occurrences().size(); oi++) {
          Findings.Occurrence o = g.occurrences().get(oi);
          out.beginObject();
          out.member("file", o.file());
          if (o.line() > 0) {
            out.member("line", o.line());
            if (o.column() > 0) {
              out.member("column", o.column());
            }
          }
          if (o.path() != null) {
            out.member("path", rendered.get(oi));
          }
          out.endObject();
        }
        out.endArray();
        out.endObject();
      }
    }
    out.endArray();
    out.endObject();
    out.finish();
  }

  private static void writeProblem(JsonOut out, Problem p) throws IOException {
    out.name("problem").beginObject();
    out.member("code", p.code());
    String member = p.member();
    if (member != null) {
      out.member("member", member);
    }
    if (p.binding() >= 0) {
      out.name("bindings").beginArray().value(p.binding());
      if (p.otherBinding() >= 0) {
        out.value(p.otherBinding());
      }
      out.endArray();
    }
    String detail = p.detail();
    if (detail != null) {
      out.member("detail", detail);
    }
    out.endObject();
  }

  private static void writeBinding(JsonOut out, Binding b, @Nullable Codelist codelist, Counts c)
      throws IOException {
    out.beginObject();
    out.name("property");
    writeName(out, b.property());
    List<QName> types = b.featureTypes();
    if (types != null) {
      out.name("featureTypes").beginArray();
      for (QName t : types) {
        writeName(out, t);
      }
      out.endArray();
    }
    out.name("codelist").beginObject();
    out.member("id", b.codelist().id());
    out.name("digest").beginObject();
    out.member("algorithm", b.codelist().digest().algorithm());
    out.member("value", b.codelist().digest().value());
    out.endObject().endObject();
    if (codelist != null) {
      out.member("codelistId", codelist.id());
      out.member("extensibility", codelist.extensibility());
    }
    out.member("extensionValues", b.extensionValues().json());
    out.member("voidValues", b.voidValues().json());
    out.name("counts").beginObject();
    out.member("boundProperties", c.boundProperties);
    out.member("countedValues", c.counted());
    out.member("validValues", c.valid);
    out.member("invalidValues", c.invalid);
    out.member("notInCodelist", c.notInCodelist);
    out.member("retiredOrSuperseded", c.retiredOrSuperseded);
    out.member("extension", c.extension);
    out.member("void", c.voidValues);
    out.member("notAReference", c.notAReference);
    out.endObject();
    out.endObject();
  }

  private static void writeName(JsonOut out, QName name) throws IOException {
    out.beginObject();
    out.member("namespace", name.getNamespaceURI());
    out.member("localName", name.getLocalPart());
    out.endObject();
  }
}
