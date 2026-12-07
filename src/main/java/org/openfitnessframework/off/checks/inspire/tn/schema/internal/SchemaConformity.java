package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import javax.xml.validation.Schema;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.FileOutcome;
import org.openfitnessframework.off.checks.inspire.tn.gml.HardenedXml;
import org.openfitnessframework.off.checks.inspire.tn.gml.Limit;
import org.openfitnessframework.off.checks.inspire.tn.gml.ProblemCode;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReadingProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.SnapshotFiles;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;
import org.openfitnessframework.off.engine.spi.EvidenceFile;

/**
 * One run of the XML schema conformity check: check configuration, parameters, bundle, schema set,
 * every file, outcome and evidence.
 *
 * <p>Outcome precedence (AC-9): an invalid check configuration or an unusable bundle gives {@code
 * earl:cantTell} with reason {@code EXECUTION_ERROR}; with a compiled schema set, no files give
 * {@code earl:inapplicable}; any invalid file gives {@code earl:failed}; any file that could not be
 * assessed gives {@code earl:cantTell} with reason {@code INCONCLUSIVE}; otherwise {@code
 * earl:passed}. The code of a {@code earl:cantTell} is the record's only limitation and is in the
 * evidence.
 */
public final class SchemaConformity {

  /** The file name of the evidence in the output directory. */
  public static final String EVIDENCE_FILE = "xml-schema-conformity.json";

  /** The limitation of an invalid check configuration. */
  public static final String CHECK_CONFIGURATION_INVALID = "CHECK_CONFIGURATION_INVALID";

  /** The limitation of files that could not be assessed. */
  public static final String FILE_NOT_ASSESSABLE = "FILE_NOT_ASSESSABLE";

  /** The parameter with the bundle's ArtifactRef. */
  static final String SCHEMA = "schema";

  /** The parameter with the entry schema URLs. */
  static final String ENTRY_SCHEMAS = "entrySchemas";

  private final String definition;

  /**
   * A run for a definition.
   *
   * @param definition the definition id written into the evidence
   */
  public SchemaConformity(String definition) {
    this.definition = definition;
  }

  /** The outcome of one file. */
  private enum FileResult {
    VALID("valid"),
    INVALID("invalid"),
    NOT_ASSESSABLE("notAssessable");

    final String json;

    FileResult(String json) {
      this.json = json;
    }
  }

  /** One file line of the evidence. */
  private record FileLine(
      String file, FileResult result, long errors, long warnings, @Nullable ProblemCode problem) {}

  /**
   * Runs the check.
   *
   * @param context the check context
   * @return the result
   * @throws InterruptedException if the deadline passed (the thread was interrupted)
   * @throws IOException if the evidence cannot be written
   */
  public CheckResult run(CheckContext context) throws InterruptedException, IOException {
    ArtifactRef schemaRef = schemaRef(context.parameters());
    List<String> entrySchemas = entrySchemas(context.parameters());
    Report report = new Report(schemaRef, entrySchemas);

    CheckSettings.Read settings = CheckSettings.read(context.checkConfiguration().orElse(null));
    CheckSettings caps = settings.settings();
    if (caps == null) {
      report.configurationProblem = settings.invalidMember();
      return cantTell(context, report, CHECK_CONFIGURATION_INVALID, ResultReason.EXECUTION_ERROR);
    }
    report.settings = caps;

    Optional<byte[]> bytes = context.artifact(schemaRef);
    BundleProblem problem;
    Schema schema = null;
    if (bytes.isEmpty()) {
      problem = BundleProblem.unavailable();
    } else {
      SchemaBundle.Read bundle = SchemaBundle.read(bytes.get());
      SchemaBundle read = bundle.bundle();
      problem = bundle.problem();
      if (read != null) {
        SchemaSet.Compiled compiled = SchemaSet.compile(read, entrySchemas);
        problem = compiled.problem();
        schema = compiled.schema();
      }
    }
    if (problem != null || schema == null) {
      BundleProblem p = problem == null ? BundleProblem.compile(null, null, 0, 0) : problem;
      report.bundleProblem = p;
      return cantTell(context, report, p.code().name(), ResultReason.EXECUTION_ERROR);
    }

    SnapshotFiles files = SnapshotFiles.of(context);
    Findings findings = new Findings(caps.maxErrorGroups(), caps.maxOccurrencesPerGroup());
    report.findings = findings;
    HardenedXml xml = HardenedXml.create();
    List<String> paths = files.paths();
    for (int i = 0; i < paths.size(); i++) {
      report.files.add(validate(xml, files, schema, findings, i, paths.get(i)));
    }
    long invalid = report.count(FileResult.INVALID);
    long notAssessable = report.count(FileResult.NOT_ASSESSABLE);
    write(context, report);
    if (paths.isEmpty()) {
      return result(CheckResult.test(Outcome.INAPPLICABLE), report);
    }
    if (invalid > 0) {
      return result(CheckResult.test(Outcome.FAILED), report);
    }
    if (notAssessable > 0) {
      return result(
          CheckResult.cantTell(ResultReason.INCONCLUSIVE)
              .withLimitations(List.of(FILE_NOT_ASSESSABLE)),
          report);
    }
    return result(CheckResult.test(Outcome.PASSED), report);
  }

  private static FileLine validate(
      HardenedXml xml,
      SnapshotFiles files,
      Schema schema,
      Findings findings,
      int index,
      String path)
      throws InterruptedException {
    FileValidation validation = new FileValidation(schema, findings, index, path);
    HardenedXml.Result read = xml.read(files, path, validation);
    ReadingProblem problem = read.problem();
    if (problem == null) {
      validation.endDocument();
    } else {
      ElementPath at = read.outcome() == FileOutcome.INCOMPLETE ? validation.openPath() : null;
      findings.add(
          problem.code().name(),
          fileMessage(problem),
          index,
          path,
          problem.line(),
          problem.column(),
          () -> at);
    }
    ProblemCode code = problem == null ? null : problem.code();
    FileResult result;
    if (validation.errors() > 0
        || code == ProblemCode.XML_NOT_WELL_FORMED
        || code == ProblemCode.ENCODING_ERROR) {
      result = FileResult.INVALID;
    } else if (code != null) {
      result = FileResult.NOT_ASSESSABLE;
    } else {
      result = FileResult.VALID;
    }
    return new FileLine(path, result, validation.errors(), validation.warnings(), code);
  }

  /** The fixed English message of a file problem; never file content. */
  static String fileMessage(ReadingProblem problem) {
    return switch (problem.code()) {
      case XML_NOT_WELL_FORMED -> "The file is not well-formed XML.";
      case ENCODING_ERROR ->
          "The file cannot be decoded: bytes invalid in its encoding, an unsupported encoding, or"
              + " a byte order mark that contradicts the declared encoding.";
      case DTD_NOT_ALLOWED -> "The file has a DOCTYPE declaration, which is not allowed.";
      case LIMIT_EXCEEDED -> {
        Limit limit = problem.limit();
        yield limit == null
            ? "A reading limit is exceeded."
            : "A reading limit is exceeded: "
                + limit.description()
                + " above "
                + limit.value()
                + ".";
      }
      default -> "The file cannot be read.";
    };
  }

  private CheckResult cantTell(
      CheckContext context, Report report, String code, ResultReason reason) throws IOException {
    write(context, report);
    return CheckResult.cantTell(reason)
        .withLimitations(List.of(code))
        .withEvidence(List.of(evidenceFile()));
  }

  private static CheckResult result(CheckResult.Test result, Report report) {
    Map<String, JsonValue> details = new LinkedHashMap<>();
    details.put("files", number(report.files.size()));
    details.put("invalid", number(report.count(FileResult.INVALID)));
    details.put("notAssessable", number(report.count(FileResult.NOT_ASSESSABLE)));
    details.put("errors", number(report.errors()));
    details.put("warnings", number(report.warnings()));
    return result.withDetails(new JsonObject(details)).withEvidence(List.of(evidenceFile()));
  }

  private static EvidenceFile evidenceFile() {
    return new EvidenceFile(
        EVIDENCE_FILE,
        "application/json",
        EvidenceRole.LOG,
        "XML schema validation: counts, files and grouped errors");
  }

  private static JsonNumber number(long n) {
    return new JsonNumber(Long.toString(n));
  }

  /** The parameter {@code schema}; the engine has validated it against the parameter schema. */
  static ArtifactRef schemaRef(JsonObject parameters) {
    JsonValue value = parameters.members().get(SCHEMA);
    if (value == null) {
      throw new IllegalArgumentException("parameter schema is missing");
    }
    Validation<ArtifactRef> ref = ArtifactRef.read(value);
    if (!ref.isValid()) {
      throw new IllegalArgumentException("parameter schema is not an ArtifactRef");
    }
    return ref.value();
  }

  /** The parameter {@code entrySchemas}, as given. */
  static List<String> entrySchemas(JsonObject parameters) {
    if (!(parameters.members().get(ENTRY_SCHEMAS) instanceof JsonArray array)
        || array.elements().isEmpty()) {
      throw new IllegalArgumentException("parameter entrySchemas must be a non-empty array");
    }
    List<String> urls = new ArrayList<>();
    for (JsonValue v : array.elements()) {
      if (!(v instanceof JsonString s)) {
        throw new IllegalArgumentException("parameter entrySchemas must contain strings");
      }
      urls.add(s.value());
    }
    return List.copyOf(urls);
  }

  // ---- evidence --------------------------------------------------------------------------

  /** What the evidence reports. */
  private static final class Report {
    final ArtifactRef schema;
    final List<String> entrySchemas;
    @Nullable CheckSettings settings;
    @Nullable String configurationProblem;
    @Nullable BundleProblem bundleProblem;
    @Nullable Findings findings;
    final List<FileLine> files = new ArrayList<>();

    Report(ArtifactRef schema, List<String> entrySchemas) {
      this.schema = schema;
      this.entrySchemas = entrySchemas;
    }

    long count(FileResult result) {
      return files.stream().filter(f -> f.result() == result).count();
    }

    long errors() {
      return files.stream().mapToLong(FileLine::errors).sum();
    }

    long warnings() {
      return files.stream().mapToLong(FileLine::warnings).sum();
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
    Namespaces namespaces = new Namespaces();
    List<List<String>> renderedPaths = new ArrayList<>();
    if (findings != null) {
      for (Findings.Group g : findings.groups()) {
        List<String> rendered = new ArrayList<>();
        for (Findings.Occurrence o : g.occurrences) {
          ElementPath path = o.path();
          rendered.add(path == null ? "" : namespaces.render(path));
        }
        renderedPaths.add(rendered);
      }
    }

    out.beginObject();
    out.member("definition", definition);
    out.name("schema").beginObject();
    out.member("id", report.schema.id());
    out.name("digest").beginObject();
    out.member("algorithm", report.schema.digest().algorithm());
    out.member("value", report.schema.digest().value());
    out.endObject().endObject();
    out.name("entrySchemas").beginArray();
    for (String url : report.entrySchemas) {
      out.value(url);
    }
    out.endArray();
    CheckSettings settings = report.settings;
    if (settings != null) {
      out.name("checkConfiguration").beginObject();
      out.member(CheckSettings.MAX_ERROR_GROUPS, settings.maxErrorGroups());
      out.member(CheckSettings.MAX_OCCURRENCES_PER_GROUP, settings.maxOccurrencesPerGroup());
      out.endObject();
    }
    String member = report.configurationProblem;
    if (member != null) {
      out.name("problem").beginObject();
      out.member("code", CHECK_CONFIGURATION_INVALID);
      out.member("member", member);
      out.endObject();
    }
    BundleProblem bundle = report.bundleProblem;
    if (bundle != null) {
      writeBundleProblem(out, bundle);
    }
    out.name("counts").beginObject();
    out.member("files", report.files.size());
    out.member("valid", report.count(FileResult.VALID));
    out.member("invalid", report.count(FileResult.INVALID));
    out.member("notAssessable", report.count(FileResult.NOT_ASSESSABLE));
    out.member("errors", report.errors());
    out.member("warnings", report.warnings());
    out.member("groups", findings == null ? 0 : findings.groups().size());
    out.member("groupsOmitted", findings == null ? 0 : findings.groupsOmitted());
    out.member("truncated", findings != null && findings.truncated());
    out.endObject();
    out.name("files").beginArray();
    for (FileLine f : report.files) {
      out.beginObject();
      out.member("file", f.file());
      out.member("outcome", f.result().json);
      out.member("errors", f.errors());
      out.member("warnings", f.warnings());
      ProblemCode code = f.problem();
      if (code != null) {
        out.member("problem", code.name());
      }
      out.endObject();
    }
    out.endArray();
    out.name("namespaces").beginObject();
    for (Map.Entry<String, String> e : namespaces.map.entrySet()) {
      out.member(e.getKey(), e.getValue());
    }
    out.endObject();
    out.name("groups").beginArray();
    if (findings != null) {
      int gi = 0;
      for (Findings.Group g : findings.groups()) {
        List<String> rendered = renderedPaths.get(gi++);
        out.beginObject();
        out.member("constraint", g.constraint);
        out.member("message", g.message);
        out.member("count", g.count);
        out.member("files", g.files);
        out.name("occurrences").beginArray();
        for (int oi = 0; oi < g.occurrences.size(); oi++) {
          Findings.Occurrence o = g.occurrences.get(oi);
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

  private static void writeBundleProblem(JsonOut out, BundleProblem p) throws IOException {
    out.name("problem").beginObject();
    out.member("code", p.code().name());
    out.member("detail", p.detail().name());
    String entry = p.entry();
    if (entry != null) {
      out.member("entry", entry);
    }
    String url = p.url();
    if (url != null) {
      out.member("url", url);
    }
    String namespace = p.namespace();
    if (namespace != null) {
      out.member("namespace", namespace);
    }
    String constraint = p.constraint();
    if (constraint != null) {
      out.member("constraint", constraint);
    }
    if (p.line() > 0) {
      out.member("line", p.line());
      if (p.column() > 0) {
        out.member("column", p.column());
      }
    }
    out.endObject();
  }

  /**
   * The prefixes used in paths and their namespaces. A prefix is that of the document; if two
   * documents use one prefix for different namespaces, the later one gets a numbered alias.
   */
  static final class Namespaces {
    final Map<String, String> map = new TreeMap<>(SchemaConformity::compareCodePoints);

    String render(ElementPath path) {
      StringBuilder sb = new StringBuilder();
      if (path.rooted()) {
        sb.append('/');
      }
      List<ElementPath.Step> steps = path.steps();
      for (int i = 0; i < steps.size(); i++) {
        ElementPath.Step s = steps.get(i);
        if (i > 0) {
          sb.append('/');
        }
        sb.append(name(s.prefix(), s.namespace(), s.localName()));
        String id = s.id();
        String idPrefix = s.idPrefix();
        if (id != null && idPrefix != null) {
          sb.append("[@")
              .append(name(idPrefix, HardenedXml.gmlNamespace(), "id"))
              .append("='")
              .append(id)
              .append("']");
        } else if (s.indexed()) {
          sb.append('[').append(s.index()).append(']');
        }
      }
      return sb.toString();
    }

    private String name(String prefix, String namespace, String local) {
      if (namespace.isEmpty()) {
        return local;
      }
      String alias = alias(prefix, namespace);
      return alias.isEmpty() ? local : alias + ":" + local;
    }

    private String alias(String prefix, String namespace) {
      String candidate = prefix;
      int n = 1;
      while (true) {
        String bound = map.get(candidate);
        if (bound == null) {
          map.put(candidate, namespace);
          return candidate;
        }
        if (bound.equals(namespace)) {
          return candidate;
        }
        n++;
        candidate = (prefix.isEmpty() ? "ns" : prefix) + "_" + n;
      }
    }
  }

  static int compareCodePoints(String a, String b) {
    int i = 0;
    int j = 0;
    while (i < a.length() && j < b.length()) {
      int ca = a.codePointAt(i);
      int cb = b.codePointAt(j);
      if (ca != cb) {
        return Integer.compare(ca, cb);
      }
      i += Character.charCount(ca);
      j += Character.charCount(cb);
    }
    return Integer.compare(a.length() - i, b.length() - j);
  }
}
