package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
import org.openfitnessframework.off.checks.inspire.tn.gml.EndPoints;
import org.openfitnessframework.off.checks.inspire.tn.gml.FileOutcome;
import org.openfitnessframework.off.checks.inspire.tn.gml.FileResult;
import org.openfitnessframework.off.checks.inspire.tn.gml.GeometryProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.GeometryReader;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlPosition;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlSnapshot;
import org.openfitnessframework.off.checks.inspire.tn.gml.LinkElement;
import org.openfitnessframework.off.checks.inspire.tn.gml.NodeProperty;
import org.openfitnessframework.off.checks.inspire.tn.gml.ProblemCode;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReadingProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.SnapshotFiles;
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
 * One run of the link–node geometry check: check configuration, parameters, reading (PROJ-4's
 * index, then the node points, then the links), the judgement of every link end, outcome and
 * evidence.
 *
 * <p>Precedence (AC-12): an invalid check configuration ({@code CHECK_CONFIGURATION_INVALID}), an
 * invalid identifier rule or a {@code projectedCrs} entry naming a built-in geographic CRS ({@code
 * CHECK_PARAMETERS_INVALID}) give {@code earl:cantTell} with {@code EXECUTION_ERROR} without
 * reading; after reading, an end beyond the tolerance or a swapped link gives {@code earl:failed};
 * else a file not read completely gives {@code earl:cantTell} with {@code INCONCLUSIVE} ({@code
 * FILE_NOT_ASSESSABLE}); else no link gives {@code earl:inapplicable}; else no assessable end gives
 * {@code earl:cantTell} with {@code INCONCLUSIVE} ({@code NO_ASSESSABLE_LINK}); else {@code
 * earl:passed}, with the limitation {@code LINKS_NOT_ASSESSABLE} if some end was not assessable.
 */
public final class LinkNodeGeometry {

  /** The file name of the evidence in the output directory. */
  public static final String EVIDENCE_FILE = "inspire-tn-link-node-geometry.json";

  /** The limitation of an invalid check configuration. */
  public static final String CHECK_CONFIGURATION_INVALID = "CHECK_CONFIGURATION_INVALID";

  /** The limitation of an invalid identifier rule or an unusable projected CRS. */
  public static final String CHECK_PARAMETERS_INVALID = "CHECK_PARAMETERS_INVALID";

  /** The limitation of files that could not be read completely. */
  public static final String FILE_NOT_ASSESSABLE = "FILE_NOT_ASSESSABLE";

  /** The limitation of links of which no end could be assessed. */
  public static final String NO_ASSESSABLE_LINK = "NO_ASSESSABLE_LINK";

  /** The limitation of a pass in which some ends could not be assessed. */
  public static final String LINKS_NOT_ASSESSABLE = "LINKS_NOT_ASSESSABLE";

  /** The code of an end beyond the tolerance. */
  static final String ENDPOINT_BEYOND_TOLERANCE = "ENDPOINT_BEYOND_TOLERANCE";

  /** The code of a link drawn in the opposite direction. */
  static final String ENDS_SWAPPED = "ENDS_SWAPPED";

  /** The namespace of the INSPIRE Generic Network Model 4.0. */
  static final String NET = "http://inspire.ec.europa.eu/schemas/net/4.0";

  static final QName CENTRELINE = new QName(NET, "centrelineGeometry");
  static final QName START_NODE = new QName(NET, "startNode");
  static final QName END_NODE = new QName(NET, "endNode");
  static final QName NODE_GEOMETRY = new QName(NET, "geometry");

  /** The upper bounds of the histogram buckets in metres; a last bucket holds the rest. */
  static final List<BigDecimal> BUCKETS =
      List.of(
          new BigDecimal("0.001"),
          new BigDecimal("0.01"),
          new BigDecimal("0.1"),
          new BigDecimal("1"),
          new BigDecimal("10"),
          new BigDecimal("100"));

  private static final double[] BOUNDS = {0.001, 0.01, 0.1, 1, 10, 100};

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
  public LinkNodeGeometry(String definition) {
    this.definition = definition;
  }

  /** One file line of the evidence. */
  private record FileLine(String file, FileOutcome outcome, long links, @Nullable String problem) {}

  /** What went wrong before reading, for the evidence. */
  private record Problem(
      String code, @Nullable String member, int identifierRule, int projectedCrs) {}

  /**
   * One judged end with a distance or a failure, for an occurrence.
   *
   * @param distance the distance rounded to millimetres
   * @param node the node reference as it may appear in evidence
   * @param linkPoint the link's point
   * @param nodePoint the node's point
   */
  private record EndDetail(
      BigDecimal distance, String node, GmlPosition linkPoint, GmlPosition nodePoint) {}

  /**
   * The details of a listed occurrence beyond PROJ-5's members.
   *
   * @param ends the end (beyond tolerance) or both ends (swapped)
   * @param node the node reference of a not-assessable end, or {@code null}
   * @param geometry {@code link} or {@code node} for a not-assessable geometry or CRS, or {@code
   *     null}
   */
  private record Detail(List<EndDetail> ends, @Nullable String node, @Nullable String geometry) {}

  /** The judgement of one end. */
  private static final class End {
    @Nullable EndCode code;
    @Nullable String geometry;
    @Nullable String node;
    int nodeObject = -1;
    @Nullable GmlPosition linkPoint;
    int crs;
    double distance;

    boolean assessed() {
      return code == null;
    }
  }

  /**
   * Runs the check.
   *
   * @param context the check context
   * @return the result
   * @throws InterruptedException if the deadline passed (the thread was interrupted)
   * @throws IOException if the evidence cannot be written
   */
  public CheckResult run(CheckContext context) throws InterruptedException, IOException {
    Parameters parameters = Parameters.read(context.parameters());
    Report report = new Report(parameters);

    CheckSettings.Read read = CheckSettings.read(context.checkConfiguration().orElse(null));
    CheckSettings settings = read.settings();
    if (settings == null) {
      report.problem = new Problem(CHECK_CONFIGURATION_INVALID, read.invalidMember(), -1, -1);
      return executionError(context, report);
    }
    report.settings = settings;
    ResolutionParameters resolution = parameters.resolution();
    int invalidRule = resolution.firstInvalidRule();
    if (invalidRule >= 0) {
      report.problem = new Problem(CHECK_PARAMETERS_INVALID, null, invalidRule, -1);
      return executionError(context, report);
    }
    int invalidCrs = parameters.firstInvalidProjectedCrs();
    if (invalidCrs >= 0) {
      report.problem = new Problem(CHECK_PARAMETERS_INVALID, null, -1, invalidCrs);
      return executionError(context, report);
    }

    SnapshotFiles files = SnapshotFiles.of(context);
    GmlSnapshot snapshot = resolution.reader().read(files);
    ReferenceResolver resolver = new ReferenceResolver(snapshot, resolution);
    Findings findings = new Findings(settings.maxErrorGroups(), settings.maxOccurrencesPerGroup());
    report.findings = findings;
    Assessment assessment = new Assessment(report, parameters, snapshot, resolver, findings);
    assessment.nodes(files);
    assessment.links(files);

    CheckResult.Test result;
    if (report.beyond > 0 || report.swapped > 0) {
      result = CheckResult.test(Outcome.FAILED);
    } else if (!resolver.allFilesReadCompletely()) {
      report.limitation = FILE_NOT_ASSESSABLE;
      result =
          CheckResult.cantTell(ResultReason.INCONCLUSIVE)
              .withLimitations(List.of(FILE_NOT_ASSESSABLE));
    } else if (report.links == 0) {
      result = CheckResult.test(Outcome.INAPPLICABLE);
    } else if (report.assessed == 0) {
      report.limitation = NO_ASSESSABLE_LINK;
      result =
          CheckResult.cantTell(ResultReason.INCONCLUSIVE)
              .withLimitations(List.of(NO_ASSESSABLE_LINK));
    } else if (report.notAssessable() > 0) {
      report.limitation = LINKS_NOT_ASSESSABLE;
      result = CheckResult.test(Outcome.PASSED).withLimitations(List.of(LINKS_NOT_ASSESSABLE));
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
    details.put("links", number(report.links));
    details.put("endsAssessed", number(report.assessed));
    details.put("within", number(report.within));
    details.put("beyond", number(report.beyond));
    details.put("swappedLinks", number(report.swapped));
    details.put("notAssessable", number(report.notAssessable()));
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
        "Link–node geometry: parameters, counts, distance histogram, files and grouped findings");
  }

  /**
   * The distance in metres with three decimals, rounded half up.
   *
   * @param distance the distance
   * @return the rounded distance
   */
  static BigDecimal millimetres(double distance) {
    return new BigDecimal(distance).setScale(3, RoundingMode.HALF_UP);
  }

  /**
   * The histogram bucket of a distance: the smallest bucket that holds it.
   *
   * @param distance the distance
   * @return the bucket's index, {@code BUCKETS.size()} for the last one
   */
  static int bucket(double distance) {
    for (int i = 0; i < BOUNDS.length; i++) {
      if (distance <= BOUNDS[i]) {
        return i;
      }
    }
    return BOUNDS.length;
  }

  // ---- assessment ------------------------------------------------------------------------

  /** Reads the node points and then the links, and judges every link end. */
  private static final class Assessment {
    private final Report report;
    private final GmlSnapshot snapshot;
    private final ReferenceResolver resolver;
    private final Findings findings;
    private final List<QName> nodeTypes;
    private final Set<Integer> projected;
    private final GeometryReader reader;
    private final double tolerance;
    private @Nullable NodeTable nodeTable;

    Assessment(
        Report report,
        Parameters parameters,
        GmlSnapshot snapshot,
        ReferenceResolver resolver,
        Findings findings) {
      this.report = report;
      this.snapshot = snapshot;
      this.resolver = resolver;
      this.findings = findings;
      this.nodeTypes = parameters.nodeTypes();
      this.projected = new HashSet<>(parameters.projectedCodes());
      this.tolerance = parameters.tolerance().doubleValue();
      this.reader =
          GeometryReader.create(
              new GeometryReader.Names(
                  new HashSet<>(parameters.linkTypes()),
                  new HashSet<>(parameters.nodeTypes()),
                  CENTRELINE,
                  START_NODE,
                  END_NODE,
                  NODE_GEOMETRY),
              this::dimension);
    }

    /** The dimension of a supported CRS, 0 for any other. */
    private int dimension(String srsName) {
      int code = Crs.code(srsName);
      if (code == 4937 || code == 4979) {
        return 3;
      }
      return isSupported(code) ? 2 : 0;
    }

    private boolean isSupported(int code) {
      return code >= 0
          && (Crs.ellipsoid(code) != null
              || Crs.isBuiltInProjected(code)
              || projected.contains(code));
    }

    /** Pass 2: the points of the nodes, from the files that hold node objects. */
    void nodes(SnapshotFiles files) throws InterruptedException {
      Set<QName> types = new HashSet<>(nodeTypes);
      int objects = snapshot.objects().size();
      int count = 0;
      for (int i = 0; i < objects; i++) {
        if (types.contains(snapshot.objectElement(i))) {
          count++;
        }
      }
      int[] nodes = new int[count];
      int n = 0;
      for (int i = 0; i < objects; i++) {
        if (types.contains(snapshot.objectElement(i))) {
          nodes[n++] = i;
        }
      }
      NodeTable table = new NodeTable(objects, nodes);
      nodeTable = table;
      List<FileResult> results = snapshot.files();
      for (int f = 0; f < results.size(); f++) {
        if (!holds(f, types)) {
          continue;
        }
        reader.read(
            files,
            results.get(f).path(),
            snapshot.firstObject(f),
            false,
            true,
            new GeometryReader.Sink() {
              @Override
              public void node(int object, EndPoints point) {
                table.put(object, point);
              }

              @Override
              public void link(LinkElement link) {
                // links are read in pass 3
              }
            });
      }
    }

    private boolean holds(int file, Set<QName> types) {
      for (int i = snapshot.firstObject(file); i < snapshot.objectEnd(file); i++) {
        if (types.contains(snapshot.objectElement(i))) {
          return true;
        }
      }
      return false;
    }

    /** Pass 3: the links, file by file in reading order, each judged when it ends. */
    void links(SnapshotFiles files) throws InterruptedException {
      Set<QName> types = new HashSet<>(report.parameters.linkTypes());
      Map<String, List<ReadingProblem>> stops = new HashMap<>();
      for (ReadingProblem p : snapshot.problems()) {
        if (STOPPING.contains(p.code())) {
          stops.computeIfAbsent(p.file(), k -> new ArrayList<>()).add(p);
        }
      }
      List<FileResult> results = snapshot.files();
      for (int f = 0; f < results.size(); f++) {
        if (Thread.interrupted()) {
          throw new InterruptedException("the assessment was interrupted");
        }
        FileResult file = results.get(f);
        long[] links = new long[1];
        if (holds(f, types)) {
          int fileIndex = f;
          reader.read(
              files,
              file.path(),
              snapshot.firstObject(f),
              true,
              false,
              new GeometryReader.Sink() {
                @Override
                public void node(int object, EndPoints point) {
                  // nodes were read in pass 2
                }

                @Override
                public void link(LinkElement link) {
                  links[0]++;
                  judge(link, fileIndex, file.path());
                }
              });
        }
        String code = null;
        for (ReadingProblem p : stops.getOrDefault(file.path(), List.of())) {
          code = p.code().name();
          add(Message.text(FileProblems.message(p)), code, f, p.file(), p.line(), p.column(), null);
        }
        report.files.add(new FileLine(file.path(), file.outcome(), links[0], code));
      }
    }

    private void judge(LinkElement link, int fileIndex, String file) {
      report.links++;
      QName type = snapshot.objectElement(link.object());
      End start = end(link, true, fileIndex);
      End end = end(link, false, fileIndex);
      for (End e : List.of(start, end)) {
        EndCode code = e.code;
        if (code == null) {
          report.assessed++;
          report.histogram[bucket(e.distance)]++;
        } else {
          report.notAssessable.merge(code, 1L, Long::sum);
        }
      }
      if (isSwapped(link, start, end)) {
        report.swapped++;
        Detail detail = new Detail(List.of(detail(start), detail(end)), null, null);
        add(
            Message.swapped(
                type, property(link.startNode(), true), property(link.endNode(), false)),
            ENDS_SWAPPED,
            fileIndex,
            file,
            link,
            detail);
        return;
      }
      boolean first = true;
      for (End e : List.of(start, end)) {
        QName property = property(first ? link.startNode() : link.endNode(), first);
        EndCode code = e.code;
        if (code != null) {
          add(
              Message.notAssessable(type, first, property, code),
              code.name(),
              fileIndex,
              file,
              link,
              new Detail(List.of(), e.node, e.geometry));
        } else if (e.distance <= tolerance) {
          report.within++;
        } else {
          report.beyond++;
          add(
              Message.beyond(type, first, property),
              ENDPOINT_BEYOND_TOLERANCE,
              fileIndex,
              file,
              link,
              new Detail(List.of(detail(e)), null, null));
        }
        first = false;
      }
    }

    /** The name of a node property, with its document prefix if it occurs. */
    private static QName property(@Nullable NodeProperty property, boolean start) {
      QName name = start ? START_NODE : END_NODE;
      return property == null
          ? name
          : new QName(name.getNamespaceURI(), name.getLocalPart(), property.prefix());
    }

    private EndDetail detail(End e) {
      NodeTable table = Objects.requireNonNull(nodeTable);
      return new EndDetail(
          millimetres(e.distance),
          Objects.requireNonNull(e.node),
          Objects.requireNonNull(e.linkPoint),
          table.position(e.nodeObject));
    }

    /** AC-11: both ends beyond, different nodes, and each point within the other end's node. */
    private boolean isSwapped(LinkElement link, End start, End end) {
      if (!start.assessed()
          || !end.assessed()
          || start.distance <= tolerance
          || end.distance <= tolerance
          || start.nodeObject == end.nodeObject) {
        return false;
      }
      GmlPosition first = Objects.requireNonNull(link.geometry().first());
      GmlPosition last = Objects.requireNonNull(link.geometry().last());
      return crossed(first, start.crs, end) && crossed(last, end.crs, start);
    }

    /** Whether a link point lies within the tolerance of the other end's node. */
    private boolean crossed(GmlPosition point, int crs, End other) {
      if (crs != other.crs) {
        return false;
      }
      NodeTable table = Objects.requireNonNull(nodeTable);
      double d =
          distance(
              crs,
              point.first(),
              point.second(),
              table.first(other.nodeObject),
              table.second(other.nodeObject));
      return d <= tolerance;
    }

    private static double distance(int crs, double a1, double b1, double a2, double b2) {
      Crs.Ellipsoid ellipsoid = Crs.ellipsoid(crs);
      return ellipsoid != null
          ? Distances.geodesic(a1, b1, a2, b2, ellipsoid)
          : Distances.planar(a1, b1, a2, b2);
    }

    /** Judges one end: node reference, link point, node point, CRSs, distance. */
    private End end(LinkElement link, boolean isStart, int fileIndex) {
      End e = new End();
      NodeProperty property = isStart ? link.startNode() : link.endNode();
      String href = property == null ? null : property.href();
      if (property == null || (!property.isVoid() && href == null)) {
        e.code = EndCode.NODE_MISSING;
        return e;
      }
      if (property.isVoid()) {
        e.code = EndCode.NODE_VOID;
        return e;
      }
      e.node = ReferenceTargets.evidence(Objects.requireNonNull(href));
      int reference = snapshot.referenceAt(fileIndex, property.line(), property.column());
      if (reference < 0) {
        e.code = EndCode.NODE_NOT_RESOLVED;
        return e;
      }
      Resolution resolution = resolver.resolve(snapshot.references().get(reference), nodeTypes);
      switch (resolution.kind()) {
        case RESOLVED -> e.nodeObject = resolution.target();
        case EXTERNAL -> e.code = EndCode.NODE_EXTERNAL;
        case UNRESOLVED ->
            e.code =
                resolution.code() == ResolutionCode.WRONG_TARGET_TYPE
                    ? EndCode.NODE_WRONG_TYPE
                    : EndCode.NODE_NOT_RESOLVED;
        case NOT_ASSESSABLE, INVALID -> e.code = EndCode.NODE_NOT_RESOLVED;
      }
      if (e.code != null) {
        return e;
      }

      EndPoints geometry = link.geometry();
      GmlPosition point = isStart ? geometry.first() : geometry.last();
      GeometryProblem problem = geometry.problem();
      if (problem != null || point == null) {
        return fail(e, problem, "link");
      }
      int linkCrs = Crs.code(point.srsName());
      if (!isSupported(linkCrs)) {
        return fail(e, GeometryProblem.CRS_UNSUPPORTED, "link");
      }
      if (!inRange(linkCrs, point.first(), point.second())) {
        return fail(e, GeometryProblem.INVALID, "link");
      }
      e.linkPoint = point;

      NodeTable table = Objects.requireNonNull(nodeTable);
      GeometryProblem nodeProblem =
          table.isNode(e.nodeObject) ? table.problem(e.nodeObject) : GeometryProblem.MISSING;
      if (nodeProblem != null) {
        return fail(e, nodeProblem, "node");
      }
      int nodeCrs = Crs.code(table.srsName(e.nodeObject));
      if (!isSupported(nodeCrs)) {
        return fail(e, GeometryProblem.CRS_UNSUPPORTED, "node");
      }
      double nodeFirst = table.first(e.nodeObject);
      double nodeSecond = table.second(e.nodeObject);
      if (!inRange(nodeCrs, nodeFirst, nodeSecond)) {
        return fail(e, GeometryProblem.INVALID, "node");
      }
      if (linkCrs != nodeCrs) {
        e.code = EndCode.CRS_MISMATCH;
        return e;
      }
      e.crs = linkCrs;
      e.distance = distance(linkCrs, point.first(), point.second(), nodeFirst, nodeSecond);
      return e;
    }

    private static End fail(End e, @Nullable GeometryProblem problem, String geometry) {
      e.geometry = geometry;
      e.code =
          switch (problem == null ? GeometryProblem.MISSING : problem) {
            case MISSING -> EndCode.GEOMETRY_MISSING;
            case BY_REFERENCE -> EndCode.GEOMETRY_BY_REFERENCE;
            case UNSUPPORTED -> EndCode.GEOMETRY_UNSUPPORTED;
            case INVALID -> EndCode.GEOMETRY_INVALID;
            case CRS_MISSING -> EndCode.CRS_MISSING;
            case CRS_UNSUPPORTED -> EndCode.CRS_UNSUPPORTED;
          };
      return e;
    }

    /** EC-6: latitude within ±90° and longitude within ±180° for a geographic CRS. */
    private static boolean inRange(int crs, double latitude, double longitude) {
      return Crs.ellipsoid(crs) == null || (Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180);
    }

    private void add(
        Message message, String code, int fileIndex, String file, LinkElement link, Detail detail) {
      String key = message.key();
      report.messages.putIfAbsent(code + '\u0000' + key, message);
      boolean listed =
          findings.add(code, key, fileIndex, file, link.line(), link.column(), link::path, null);
      if (listed) {
        report.details.computeIfAbsent(code + '\u0000' + key, k -> new ArrayList<>()).add(detail);
      }
    }

    private void add(
        Message message,
        String code,
        int fileIndex,
        String file,
        int line,
        int column,
        @Nullable Detail detail) {
      String key = message.key();
      report.messages.putIfAbsent(code + '\u0000' + key, message);
      boolean listed = findings.add(code, key, fileIndex, file, line, column, () -> null, null);
      if (listed && detail != null) {
        report.details.computeIfAbsent(code + '\u0000' + key, k -> new ArrayList<>()).add(detail);
      }
    }
  }

  // ---- report and evidence ---------------------------------------------------------------

  /** What the evidence reports. */
  private final class Report {
    final Parameters parameters;
    final Map<String, Message> messages = new HashMap<>();
    final Map<String, List<Detail>> details = new HashMap<>();
    final List<FileLine> files = new ArrayList<>();
    final Map<EndCode, Long> notAssessable = new EnumMap<>(EndCode.class);
    final long[] histogram = new long[BUCKETS.size() + 1];
    long links;
    long assessed;
    long within;
    long beyond;
    long swapped;
    @Nullable CheckSettings settings;
    @Nullable Problem problem;
    @Nullable String limitation;
    @Nullable Findings findings;

    Report(Parameters parameters) {
      this.parameters = parameters;
    }

    long notAssessable() {
      long sum = 0;
      for (long n : notAssessable.values()) {
        sum += n;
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
            rendered.add(o.path() == null ? "" : namespaces.render(o.path()));
          }
          renderedPaths.add(rendered);
        }
        for (Findings.Group g : f.groups()) {
          Message m = messages.get(g.code() + '\u0000' + g.message());
          if (m != null) {
            m.bind(namespaces);
          }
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
      writeParameters(out);
      writeBuiltIn(out);
      writeCounts(out);
      out.name("files").beginArray();
      for (FileLine line : files) {
        out.beginObject();
        out.member("file", line.file());
        out.member("outcome", line.outcome().name());
        out.member("links", line.links());
        String code = line.problem();
        if (code != null) {
          out.member("problem", code);
        }
        out.endObject();
      }
      out.endArray();
      out.name("histogram").beginArray();
      for (int i = 0; i <= BUCKETS.size(); i++) {
        out.beginObject();
        if (i < BUCKETS.size()) {
          out.member("atMost", BUCKETS.get(i));
        } else {
          out.member("above", BUCKETS.get(BUCKETS.size() - 1));
        }
        out.member("count", histogram[i]);
        out.endObject();
      }
      out.endArray();
      out.name("totals").beginObject();
      out.member("files", files.size());
      out.member("read", files(FileOutcome.READ));
      out.member("incomplete", files(FileOutcome.INCOMPLETE));
      out.member("notRead", files(FileOutcome.NOT_READ));
      out.member("notGml32", files(FileOutcome.NOT_GML_32));
      out.member("groups", f == null ? 0 : f.groups().size());
      out.member("groupsOmitted", f == null ? 0 : f.groupsOmitted());
      out.member("truncated", f != null && f.truncated());
      out.endObject();
      out.name("namespaces").beginObject();
      for (Map.Entry<String, String> e : namespaces.map().entrySet()) {
        out.member(e.getKey(), e.getValue());
      }
      out.endObject();
      out.name("groups").beginArray();
      if (f != null) {
        int gi = 0;
        for (Findings.Group g : f.groups()) {
          writeGroup(out, g, renderedMessages.get(gi), renderedPaths.get(gi));
          gi++;
        }
      }
      out.endArray();
      out.endObject();
      out.finish();
    }

    private void writeGroup(JsonOut out, Findings.Group g, String message, List<String> paths)
        throws IOException {
      List<Detail> listed = details.getOrDefault(g.code() + '\u0000' + g.message(), List.of());
      out.beginObject();
      out.member("code", g.code());
      out.member("kind", kind(g.code()));
      out.member("message", message);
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
        String path = paths.get(oi);
        if (!path.isEmpty()) {
          out.member("path", path);
        }
        Detail d = oi < listed.size() ? listed.get(oi) : null;
        if (d != null) {
          writeDetail(out, g.code(), d);
        }
        out.endObject();
      }
      out.endArray();
      out.endObject();
    }

    private void writeDetail(JsonOut out, String code, Detail d) throws IOException {
      if (code.equals(ENDS_SWAPPED)) {
        out.name("start");
        writeEnd(out, d.ends().get(0), true);
        out.name("end");
        writeEnd(out, d.ends().get(1), true);
      } else if (code.equals(ENDPOINT_BEYOND_TOLERANCE)) {
        writeEnd(out, d.ends().get(0), false);
      } else {
        String node = d.node();
        if (node != null) {
          out.member("node", node);
        }
        String geometry = d.geometry();
        if (geometry != null) {
          out.member("geometry", geometry);
        }
      }
    }

    private void writeEnd(JsonOut out, EndDetail e, boolean object) throws IOException {
      if (object) {
        out.beginObject();
      }
      out.member("distance", e.distance());
      out.member("node", e.node());
      out.name("linkPoint");
      writePoint(out, e.linkPoint());
      out.name("nodePoint");
      writePoint(out, e.nodePoint());
      if (object) {
        out.endObject();
      }
    }

    private void writePoint(JsonOut out, GmlPosition p) throws IOException {
      out.beginObject();
      out.member("position", p.written());
      out.member("srsName", p.srsName());
      out.endObject();
    }

    private void writeParameters(JsonOut out) throws IOException {
      out.name("parameters").beginObject();
      writeNames(out, "linkTypes", parameters.linkTypes());
      writeNames(out, "nodeTypes", parameters.nodeTypes());
      out.name("tolerance").beginObject();
      out.member("value", parameters.tolerance().toPlainString());
      out.member("unit", parameters.unit());
      out.endObject();
      out.name("projectedCrs").beginArray();
      for (String crs : parameters.projectedCrs()) {
        out.value(crs);
      }
      out.endArray();
      parameters.resolution().write(out);
      out.endObject();
    }

    private void writeBuiltIn(JsonOut out) throws IOException {
      out.name("builtInCrs").beginObject();
      out.name("geographic").beginArray();
      for (int code : Crs.GEOGRAPHIC) {
        out.beginObject();
        out.member("crs", Crs.uri(code));
        out.member("ellipsoid", Objects.requireNonNull(Crs.ellipsoid(code)).json());
        out.endObject();
      }
      out.endArray();
      out.name("projected").beginArray();
      for (int code : Crs.PROJECTED) {
        out.value(Crs.uri(code));
      }
      out.endArray();
      out.endObject();
    }

    private void writeCounts(JsonOut out) throws IOException {
      out.name("counts").beginObject();
      out.member("links", links);
      out.member("ends", 2 * links);
      out.member("endsAssessed", assessed);
      out.member("within", within);
      out.member("beyond", beyond);
      out.member("swappedLinks", swapped);
      out.member("notAssessable", notAssessable());
      out.name("notAssessableByCode").beginObject();
      for (EndCode code : EndCode.values()) {
        out.member(code.name(), notAssessable.getOrDefault(code, 0L));
      }
      out.endObject();
      out.endObject();
    }
  }

  private static String kind(String code) {
    if (code.equals(ENDPOINT_BEYOND_TOLERANCE) || code.equals(ENDS_SWAPPED)) {
      return "failure";
    }
    for (EndCode c : EndCode.values()) {
      if (c.name().equals(code)) {
        return "notAssessable";
      }
    }
    return "readingProblem";
  }

  private static void writeNames(JsonOut out, String member, List<QName> names) throws IOException {
    out.name(member).beginArray();
    for (QName n : names) {
      ResolutionParameters.writeName(out, n);
    }
    out.endArray();
  }

  private static void writeProblem(JsonOut out, Problem p) throws IOException {
    out.name("problem").beginObject();
    out.member("code", p.code());
    String member = p.member();
    if (member != null) {
      out.member("member", member);
    }
    if (p.identifierRule() >= 0) {
      out.member("identifierRule", p.identifierRule());
    }
    if (p.projectedCrs() >= 0) {
      out.member("projectedCrs", p.projectedCrs());
    }
    out.endObject();
  }
}
