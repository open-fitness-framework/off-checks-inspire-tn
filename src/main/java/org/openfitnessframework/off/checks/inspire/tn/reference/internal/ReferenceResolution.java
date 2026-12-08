package org.openfitnessframework.off.checks.inspire.tn.reference.internal;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
import org.openfitnessframework.off.checks.inspire.tn.gml.FileResult;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlObject;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlSnapshot;
import org.openfitnessframework.off.checks.inspire.tn.gml.Identifier;
import org.openfitnessframework.off.checks.inspire.tn.gml.ProblemCode;
import org.openfitnessframework.off.checks.inspire.tn.gml.PropertyReader;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReadingProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.Reference;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReferenceForm;
import org.openfitnessframework.off.checks.inspire.tn.gml.SnapshotFiles;
import org.openfitnessframework.off.checks.inspire.tn.gml.VoidProperty;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ReferenceResolver;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ReferenceTargets;
import org.openfitnessframework.off.checks.inspire.tn.resolution.Resolution;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionCode;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionParameters;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;
import org.openfitnessframework.off.engine.spi.EvidenceFile;

/**
 * One run of the reference resolution check: check configuration, entries, resolution parameters,
 * reading, selection, resolution, outcome and evidence.
 *
 * <p>Precedence (AC-14): an invalid check configuration ({@code CHECK_CONFIGURATION_INVALID}),
 * overlapping entries or an invalid identifier rule ({@code CHECK_PARAMETERS_INVALID}) give {@code
 * earl:cantTell} with {@code EXECUTION_ERROR} without reading; after reading, a definitely
 * unresolved or invalid reference gives {@code earl:failed}; else a file not read completely gives
 * {@code earl:cantTell} with {@code INCONCLUSIVE} ({@code FILE_NOT_ASSESSABLE}); else no checked
 * reference gives {@code earl:inapplicable}; else {@code earl:passed}. The code is the record's
 * only limitation and is in the evidence, which is always written.
 */
public final class ReferenceResolution {

  /** The file name of the evidence in the output directory. */
  public static final String EVIDENCE_FILE = "xml-reference-resolution.json";

  /** The limitation of an invalid check configuration. */
  public static final String CHECK_CONFIGURATION_INVALID = "CHECK_CONFIGURATION_INVALID";

  /** The limitation of overlapping entries or an invalid identifier rule. */
  public static final String CHECK_PARAMETERS_INVALID = "CHECK_PARAMETERS_INVALID";

  /** The limitation of files that could not be read completely. */
  public static final String FILE_NOT_ASSESSABLE = "FILE_NOT_ASSESSABLE";

  /** The unresolved codes counted per entry, in the evidence's order. */
  static final List<ResolutionCode> UNRESOLVED_CODES =
      List.of(
          ResolutionCode.TARGET_NOT_FOUND,
          ResolutionCode.AMBIGUOUS_TARGET,
          ResolutionCode.WRONG_TARGET_TYPE,
          ResolutionCode.TARGET_FILE_NOT_IN_SNAPSHOT,
          ResolutionCode.NO_FRAGMENT);

  /** The external forms counted per entry, in the evidence's order. */
  static final List<ReferenceForm> EXTERNAL_FORMS =
      List.of(
          ReferenceForm.OUTSIDE_SNAPSHOT, ReferenceForm.ABSOLUTE, ReferenceForm.ABSOLUTE_FRAGMENT);

  private static final Set<ProblemCode> STOPPING =
      Set.of(
          ProblemCode.FILE_UNREADABLE,
          ProblemCode.XML_NOT_WELL_FORMED,
          ProblemCode.ENCODING_ERROR,
          ProblemCode.DTD_NOT_ALLOWED,
          ProblemCode.LIMIT_EXCEEDED);

  private final String definition;

  /**
   * A run for a definition.
   *
   * @param definition the definition id written into the evidence
   */
  public ReferenceResolution(String definition) {
    this.definition = definition;
  }

  /** The counts of one entry. */
  static final class Counts {
    long checked;
    long resolved;
    final Map<ResolutionCode, Long> unresolved = new EnumMap<>(ResolutionCode.class);
    long notAssessable;
    final Map<ReferenceForm, Long> external = new EnumMap<>(ReferenceForm.class);
    long invalid;
    long voidProperties;

    long unresolvedTotal() {
      return unresolved.values().stream().mapToLong(Long::longValue).sum();
    }

    long externalTotal() {
      return external.values().stream().mapToLong(Long::longValue).sum();
    }
  }

  /** One file line of the evidence. */
  private record FileLine(
      String file, FileOutcome outcome, long references, @Nullable String problem) {}

  /** What went wrong before reading, for the evidence. */
  private record Problem(
      String code, @Nullable String member, int entry, int otherEntry, int identifierRule) {}

  /** The position of an element in a file. */
  private record Position(String file, int line, int column) {}

  /**
   * Runs the check.
   *
   * @param context the check context
   * @return the result
   * @throws InterruptedException if the deadline passed (the thread was interrupted)
   * @throws IOException if the evidence cannot be written
   */
  public CheckResult run(CheckContext context) throws InterruptedException, IOException {
    List<Entry> entries = Entry.read(context.parameters());
    ResolutionParameters parameters = ResolutionParameters.read(context.parameters());
    Report report = new Report(entries, parameters);

    CheckSettings.Read read = CheckSettings.read(context.checkConfiguration().orElse(null));
    CheckSettings settings = read.settings();
    if (settings == null) {
      report.problem = new Problem(CHECK_CONFIGURATION_INVALID, read.invalidMember(), -1, -1, -1);
      return executionError(context, report);
    }
    report.settings = settings;
    int[] overlap = Entry.firstOverlap(entries);
    if (overlap != null) {
      report.problem = new Problem(CHECK_PARAMETERS_INVALID, null, overlap[0], overlap[1], -1);
      return executionError(context, report);
    }
    int invalidRule = parameters.firstInvalidRule();
    if (invalidRule >= 0) {
      report.problem = new Problem(CHECK_PARAMETERS_INVALID, null, -1, -1, invalidRule);
      return executionError(context, report);
    }

    SnapshotFiles files = SnapshotFiles.of(context);
    GmlSnapshot snapshot = parameters.reader().read(files);
    report.snapshot = snapshot;
    ReferenceResolver resolver = new ReferenceResolver(snapshot, parameters);
    Findings findings = new Findings(settings.maxErrorGroups(), settings.maxOccurrencesPerGroup());
    report.findings = findings;
    Assessment assessment = new Assessment(report, snapshot, resolver, findings);
    assessment.run();
    assessment.paths(files);

    long failing = report.total(c -> c.unresolvedTotal() + c.invalid);
    CheckResult.Test result;
    if (failing > 0) {
      result = CheckResult.test(Outcome.FAILED);
    } else if (!resolver.allFilesReadCompletely()) {
      report.limitation = FILE_NOT_ASSESSABLE;
      result =
          CheckResult.cantTell(ResultReason.INCONCLUSIVE)
              .withLimitations(List.of(FILE_NOT_ASSESSABLE));
    } else if (report.total(c -> c.checked) == 0) {
      result = CheckResult.test(Outcome.INAPPLICABLE);
    } else {
      result = CheckResult.test(Outcome.PASSED);
    }
    report.write(context);
    return withDetails(result, report);
  }

  private CheckResult executionError(CheckContext context, Report report) throws IOException {
    Problem problem = report.problem;
    String code = problem == null ? CHECK_PARAMETERS_INVALID : problem.code();
    report.limitation = code;
    report.write(context);
    return withDetails(
        CheckResult.cantTell(ResultReason.EXECUTION_ERROR).withLimitations(List.of(code)), report);
  }

  private static CheckResult withDetails(CheckResult.Test result, Report report) {
    Map<String, JsonValue> details = new LinkedHashMap<>();
    details.put("checked", number(report.total(c -> c.checked)));
    details.put("resolved", number(report.total(c -> c.resolved)));
    details.put("unresolved", number(report.total(Counts::unresolvedTotal)));
    details.put("notAssessable", number(report.total(c -> c.notAssessable)));
    details.put("external", number(report.total(Counts::externalTotal)));
    details.put("invalid", number(report.total(c -> c.invalid)));
    details.put("void", number(report.total(c -> c.voidProperties)));
    return result.withDetails(new JsonObject(details)).withEvidence(List.of(evidenceFile()));
  }

  private static JsonNumber number(long n) {
    return new JsonNumber(Long.toString(n));
  }

  private static EvidenceFile evidenceFile() {
    return new EvidenceFile(
        EVIDENCE_FILE,
        "application/json",
        EvidenceRole.LOG,
        "Reference resolution: parameters, counts, files and grouped findings");
  }

  // ---- assessment ------------------------------------------------------------------------

  /** Selects, resolves and counts the references of one reading pass. */
  private static final class Assessment {
    private final Report report;
    private final GmlSnapshot snapshot;
    private final ReferenceResolver resolver;
    private final Findings findings;
    private final Map<QName, List<Integer>> byProperty = new HashMap<>();
    private final Set<Position> voids = new HashSet<>();
    private final Map<String, Set<Position>> listed = new LinkedHashMap<>();

    Assessment(Report report, GmlSnapshot snapshot, ReferenceResolver resolver, Findings findings) {
      this.report = report;
      this.snapshot = snapshot;
      this.resolver = resolver;
      this.findings = findings;
      for (int i = 0; i < report.entries.size(); i++) {
        byProperty.computeIfAbsent(report.entries.get(i).property(), k -> new ArrayList<>()).add(i);
      }
    }

    /** The entry that selects an element, or -1 (entries never overlap). */
    private int entryOf(QName element, int enclosing, int line, int column) {
      List<Integer> candidates = byProperty.get(element);
      if (candidates == null) {
        return -1;
      }
      QName type = enclosingType(enclosing, line, column);
      for (int i : candidates) {
        if (report.entries.get(i).selects(type)) {
          return i;
        }
      }
      return -1;
    }

    /** The name of the nearest enclosing object, the element itself excluded. */
    private @Nullable QName enclosingType(int enclosing, int line, int column) {
      if (enclosing < 0) {
        return null;
      }
      GmlObject object = snapshot.object(enclosing);
      if (object.line() == line && object.column() == column) {
        int outer = object.enclosingIndex();
        return outer < 0 ? null : snapshot.object(outer).element();
      }
      return object.element();
    }

    void run() throws InterruptedException {
      for (VoidProperty v : snapshot.voidProperties()) {
        int e = entryOf(v.element(), v.enclosingIndex(), v.line(), v.column());
        if (e >= 0) {
          report.counts.get(e).voidProperties++;
          voids.add(new Position(v.file(), v.line(), v.column()));
        }
      }
      Map<String, List<ReadingProblem>> stops = new HashMap<>();
      for (ReadingProblem p : snapshot.problems()) {
        if (STOPPING.contains(p.code())) {
          stops.computeIfAbsent(p.file(), k -> new ArrayList<>()).add(p);
        }
      }
      List<Reference> references = snapshot.references();
      int next = 0;
      List<FileResult> results = snapshot.files();
      for (int fileIndex = 0; fileIndex < results.size(); fileIndex++) {
        if (Thread.interrupted()) {
          throw new InterruptedException("the assessment was interrupted");
        }
        FileResult file = results.get(fileIndex);
        long checked = 0;
        while (next < references.size()) {
          Reference r = references.get(next);
          if (!r.file().equals(file.path())) {
            break;
          }
          next++;
          if (assess(r, fileIndex)) {
            checked++;
          }
        }
        String code = null;
        for (ReadingProblem p : stops.getOrDefault(file.path(), List.of())) {
          code = p.code().name();
          add(
              Message.text(FileProblems.message(p)),
              code,
              fileIndex,
              p.file(),
              p.line(),
              p.column(),
              null);
        }
        report.files.add(new FileLine(file.path(), file.outcome(), checked, code));
      }
    }

    /** Assesses one reference; returns whether it is checked. */
    private boolean assess(Reference r, int fileIndex) {
      int e = entryOf(r.element(), r.enclosingIndex(), r.line(), r.column());
      if (e < 0 || voids.contains(new Position(r.file(), r.line(), r.column()))) {
        return false;
      }
      Entry entry = report.entries.get(e);
      Counts counts = report.counts.get(e);
      counts.checked++;
      Resolution resolution = resolver.resolve(r, entry.targetTypes());
      switch (resolution.kind()) {
        case RESOLVED -> counts.resolved++;
        case EXTERNAL -> counts.external.merge(r.form(), 1L, Long::sum);
        case NOT_ASSESSABLE -> counts.notAssessable++;
        case INVALID, UNRESOLVED -> {
          ResolutionCode code = Objects.requireNonNull(resolution.code());
          if (code == ResolutionCode.INVALID_REFERENCE) {
            counts.invalid++;
          } else {
            counts.unresolved.merge(code, 1L, Long::sum);
          }
          QName found =
              resolution.target() >= 0
                  ? snapshot.object(resolution.target()).element()
                  : entry.property();
          List<QName> expected = entry.targetTypes();
          Message message =
              Message.of(code, entry.property(), found, expected == null ? List.of() : expected);
          add(
              message,
              code.name(),
              fileIndex,
              r.file(),
              r.line(),
              r.column(),
              ReferenceTargets.evidence(r.value()));
        }
      }
      return true;
    }

    private void add(
        Message message,
        String code,
        int fileIndex,
        String file,
        int line,
        int column,
        @Nullable String target) {
      String key = message.key();
      report.messages.putIfAbsent(code + '\u0000' + key, message);
      boolean isListed = findings.add(code, key, fileIndex, file, line, column, () -> null, target);
      if (isListed && target != null) {
        listed
            .computeIfAbsent(file, k -> new LinkedHashSet<>())
            .add(new Position(file, line, column));
      }
    }

    /** Builds the paths of the listed reference occurrences, one targeted pass per file. */
    void paths(SnapshotFiles files) throws InterruptedException {
      if (listed.isEmpty()) {
        return;
      }
      PropertyReader reader = PropertyReader.create(byProperty.keySet());
      for (Map.Entry<String, Set<Position>> e : listed.entrySet()) {
        Set<Position> wanted = e.getValue();
        reader.read(
            files,
            e.getKey(),
            (element, source) -> {
              Position at = new Position(element.file(), element.line(), element.column());
              if (wanted.contains(at)) {
                report.paths.put(at, source.path());
              }
            });
      }
    }
  }

  /** A functional view of one count of an entry. */
  private interface Count {
    long of(Counts counts);
  }

  // ---- report and evidence ---------------------------------------------------------------

  /** What the evidence reports. */
  private final class Report {
    final List<Entry> entries;
    final ResolutionParameters parameters;
    final List<Counts> counts = new ArrayList<>();
    final Map<String, Message> messages = new HashMap<>();
    final Map<Position, ElementPath> paths = new HashMap<>();
    final List<FileLine> files = new ArrayList<>();
    @Nullable CheckSettings settings;
    @Nullable Problem problem;
    @Nullable String limitation;
    @Nullable Findings findings;
    @Nullable GmlSnapshot snapshot;

    Report(List<Entry> entries, ResolutionParameters parameters) {
      this.entries = entries;
      this.parameters = parameters;
      for (int i = 0; i < entries.size(); i++) {
        counts.add(new Counts());
      }
    }

    long total(Count count) {
      long sum = 0;
      for (Counts c : counts) {
        sum += count.of(c);
      }
      return sum;
    }

    long files(FileOutcome outcome) {
      return files.stream().filter(f -> f.outcome() == outcome).count();
    }

    void write(CheckContext context) throws IOException {
      Files.createDirectories(context.outputDirectory());
      try (Writer w =
          new BufferedWriter(
              new OutputStreamWriter(
                  Files.newOutputStream(context.outputDirectory().resolve(EVIDENCE_FILE)),
                  StandardCharsets.UTF_8))) {
        write(new JsonOut(w));
      }
    }

    private void write(JsonOut out) throws IOException {
      Findings f = findings;
      PathNamespaces namespaces = new PathNamespaces();
      List<List<String>> renderedPaths = new ArrayList<>();
      List<String> renderedMessages = new ArrayList<>();
      if (f != null) {
        for (Findings.Group g : f.groups()) {
          List<String> rendered = new ArrayList<>();
          for (Findings.Occurrence o : g.occurrences()) {
            ElementPath path = paths.get(new Position(o.file(), o.line(), o.column()));
            rendered.add(path == null ? "" : namespaces.render(path));
          }
          renderedPaths.add(rendered);
        }
        for (Findings.Group g : f.groups()) {
          Message m = messages.get(g.code() + '\u0000' + g.message());
          renderedMessages.add(m == null ? g.message() : m.render(namespaces));
        }
      }

      out.beginObject();
      out.member("definition", definition);
      CheckSettings s = settings;
      if (s != null) {
        out.name("checkConfiguration").beginObject();
        out.member(CheckSettings.MAX_ERROR_GROUPS, s.maxErrorGroups());
        out.member(CheckSettings.MAX_OCCURRENCES_PER_GROUP, s.maxOccurrencesPerGroup());
        out.endObject();
      }
      String l = limitation;
      if (l != null) {
        out.member("limitation", l);
      }
      Problem p = problem;
      if (p != null) {
        writeProblem(out, p);
      }
      out.name("parameters").beginObject();
      parameters.write(out);
      out.endObject();
      out.name("properties").beginArray();
      for (int i = 0; i < entries.size(); i++) {
        writeEntry(out, entries.get(i), counts.get(i));
      }
      out.endArray();
      writeIdentifiers(out);
      out.name("counts").beginObject();
      out.member("files", files.size());
      out.member("read", files(FileOutcome.READ));
      out.member("incomplete", files(FileOutcome.INCOMPLETE));
      out.member("notRead", files(FileOutcome.NOT_READ));
      out.member("notGml32", files(FileOutcome.NOT_GML_32));
      out.member("checked", total(c -> c.checked));
      out.member("resolved", total(c -> c.resolved));
      out.member("unresolved", total(Counts::unresolvedTotal));
      out.member("notAssessable", total(c -> c.notAssessable));
      out.member("external", total(Counts::externalTotal));
      out.member("invalid", total(c -> c.invalid));
      out.member("void", total(c -> c.voidProperties));
      out.member("groups", f == null ? 0 : f.groups().size());
      out.member("groupsOmitted", f == null ? 0 : f.groupsOmitted());
      out.member("truncated", f != null && f.truncated());
      out.endObject();
      out.name("files").beginArray();
      for (FileLine line : files) {
        out.beginObject();
        out.member("file", line.file());
        out.member("outcome", line.outcome().name());
        out.member("checked", line.references());
        String code = line.problem();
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
      if (f != null) {
        int gi = 0;
        for (Findings.Group g : f.groups()) {
          List<String> rendered = renderedPaths.get(gi);
          out.beginObject();
          out.member("code", g.code());
          out.member("message", renderedMessages.get(gi));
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
            String path = rendered.get(oi);
            if (!path.isEmpty()) {
              out.member("path", path);
            }
            String target = o.target();
            if (target != null) {
              out.member("target", target);
            }
            out.endObject();
          }
          out.endArray();
          out.endObject();
          gi++;
        }
      }
      out.endArray();
      out.endObject();
      out.finish();
    }

    private void writeIdentifiers(JsonOut out) throws IOException {
      GmlSnapshot read = snapshot;
      out.name("identifiers").beginObject();
      long withIdentifiers = 0;
      if (read != null) {
        BitSet objects = new BitSet();
        for (Identifier i : read.identifiers()) {
          objects.set(i.objectIndex());
        }
        withIdentifiers = objects.cardinality();
      }
      out.member("objectsWithIdentifiers", withIdentifiers);
      out.member(
          "identifiersHeldBySeveralObjects",
          read == null ? 0 : read.identifiersHeldBySeveralObjects());
      out.name("rules").beginArray();
      for (int i = 0; i < parameters.identifierRules().size(); i++) {
        out.beginObject();
        out.member("matched", read == null ? 0 : read.ruleMatches(i));
        out.member("partsMissing", read == null ? 0 : read.ruleIncomplete(i));
        out.endObject();
      }
      out.endArray();
      out.endObject();
    }
  }

  private static void writeProblem(JsonOut out, Problem p) throws IOException {
    out.name("problem").beginObject();
    out.member("code", p.code());
    String member = p.member();
    if (member != null) {
      out.member("member", member);
    }
    if (p.entry() >= 0) {
      out.name("properties").beginArray().value(p.entry()).value(p.otherEntry()).endArray();
    }
    if (p.identifierRule() >= 0) {
      out.member("identifierRule", p.identifierRule());
    }
    out.endObject();
  }

  private static void writeEntry(JsonOut out, Entry e, Counts c) throws IOException {
    out.beginObject();
    out.name("property");
    ResolutionParameters.writeName(out, e.property());
    writeNames(out, "featureTypes", e.featureTypes());
    writeNames(out, "targetTypes", e.targetTypes());
    out.name("counts").beginObject();
    out.member("checked", c.checked);
    out.member("resolved", c.resolved);
    out.member("unresolved", c.unresolvedTotal());
    out.name("unresolvedByCode").beginObject();
    for (ResolutionCode code : UNRESOLVED_CODES) {
      out.member(code.name(), c.unresolved.getOrDefault(code, 0L));
    }
    out.endObject();
    out.member("notAssessable", c.notAssessable);
    out.member("external", c.externalTotal());
    out.name("externalByForm").beginObject();
    for (ReferenceForm form : EXTERNAL_FORMS) {
      out.member(form.name(), c.external.getOrDefault(form, 0L));
    }
    out.endObject();
    out.member("invalid", c.invalid);
    out.member("void", c.voidProperties);
    out.endObject();
    out.endObject();
  }

  private static void writeNames(JsonOut out, String member, @Nullable List<QName> names)
      throws IOException {
    if (names != null) {
      out.name(member).beginArray();
      for (QName n : names) {
        ResolutionParameters.writeName(out, n);
      }
      out.endArray();
    }
  }
}
