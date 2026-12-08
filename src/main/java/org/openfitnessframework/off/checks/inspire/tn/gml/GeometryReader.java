package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.Location;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/**
 * Streams one file of a snapshot through {@link HardenedXml} (PROJ-4's hardening, limits, outcomes
 * and positions) and reads the end points of link and node geometries, without a document tree and
 * without a geometry library (PROJ-8).
 *
 * <p>Objects are counted exactly as PROJ-4 does (elements that carry a GML 3.2 {@code gml:id}), so
 * that the {@code n}-th object of a file is object {@code firstObject + n} of the {@link
 * GmlSnapshot}. An object whose name is one of the link types is a link; its first centreline
 * property (a direct child) gives its geometry and its first start and end node properties its node
 * references. An object whose name is one of the node types is a node; its first geometry property
 * gives its point.
 *
 * <p>Curves: {@code gml:LineString} ({@code gml:posList} or {@code gml:pos}), {@code gml:Curve}
 * with the segments {@code gml:LineStringSegment}, {@code gml:ArcString}, {@code gml:Arc}, {@code
 * gml:Circle} (which ends where it starts), {@code gml:ArcStringByBulge}, {@code gml:ArcByBulge},
 * {@code gml:GeodesicString}, {@code gml:Geodesic}, {@code gml:CubicSpline} and {@code gml:Bezier},
 * {@code gml:CompositeCurve} and {@code gml:OrientableCurve} (reversed with {@code
 * orientation="-"}), nested freely. Points: {@code gml:Point} with exactly one {@code gml:pos}. A
 * problem anywhere in a geometry is the geometry's problem; the first one in document order counts.
 * {@code srsName} and {@code srsDimension} are taken from the coordinates element or the nearest
 * enclosing geometry element that has them; without {@code srsDimension} the dimension is the CRS's
 * ({@link CrsDimension}). Geometries count only if their element ended; a file that stops early
 * hands on its open links and nodes with what was read.
 *
 * <p>An instance is used by one thread at a time.
 */
public final class GeometryReader {

  /** The dimension of a CRS named by an {@code srsName}. */
  public interface CrsDimension {
    /**
     * The dimension.
     *
     * @param srsName the {@code srsName} without surrounding XML whitespace
     * @return its number of coordinates, or 0 if the CRS is not known
     */
    int of(String srsName);
  }

  /** Receives the links and nodes of a file. */
  public interface Sink {
    /**
     * A node ended.
     *
     * @param object the node's object index
     * @param point its point (first and last are the same position)
     */
    void node(int object, EndPoints point);

    /**
     * A link ended.
     *
     * @param link the link
     */
    void link(LinkElement link);
  }

  /**
   * The names the reader looks for.
   *
   * @param linkTypes the element names of links
   * @param nodeTypes the element names of nodes
   * @param centreline the centreline property of a link
   * @param startNode the start node property of a link
   * @param endNode the end node property of a link
   * @param nodeGeometry the geometry property of a node
   */
  public record Names(
      Set<QName> linkTypes,
      Set<QName> nodeTypes,
      QName centreline,
      QName startNode,
      QName endNode,
      QName nodeGeometry) {

    /** Checks and copies the components. */
    public Names {
      linkTypes = Set.copyOf(linkTypes);
      nodeTypes = Set.copyOf(nodeTypes);
      Objects.requireNonNull(centreline, "centreline");
      Objects.requireNonNull(startNode, "startNode");
      Objects.requireNonNull(endNode, "endNode");
      Objects.requireNonNull(nodeGeometry, "nodeGeometry");
    }
  }

  /** The segment types whose start and end are written as positions. */
  private static final Set<String> SEGMENTS =
      Set.of(
          "LineStringSegment",
          "ArcString",
          "Arc",
          "Circle",
          "ArcStringByBulge",
          "ArcByBulge",
          "GeodesicString",
          "Geodesic",
          "CubicSpline",
          "Bezier");

  private static final int FRAMES = Limit.ELEMENT_DEPTH.value() + 2;

  private final HardenedXml xml;
  private final Names names;
  private final CrsDimension dimensions;

  GeometryReader(HardenedXml xml, Names names, CrsDimension dimensions) {
    this.xml = Objects.requireNonNull(xml, "xml");
    this.names = Objects.requireNonNull(names, "names");
    this.dimensions = Objects.requireNonNull(dimensions, "dimensions");
  }

  /**
   * A reader.
   *
   * @param names the names of links, nodes and their properties
   * @param dimensions the dimension of a CRS
   * @return the reader
   */
  public static GeometryReader create(Names names, CrsDimension dimensions) {
    return new GeometryReader(HardenedXml.create(), names, dimensions);
  }

  /**
   * Reads one listed file.
   *
   * @param files the snapshot's files
   * @param path a listed, snapshot-relative path
   * @param firstObject the index of the file's first object in the snapshot ({@link
   *     GmlSnapshot#firstObject(int)})
   * @param links whether to hand on links
   * @param nodes whether to hand on nodes
   * @param sink the receiver
   * @return the file's outcome and the problem that stopped reading, if any
   * @throws InterruptedException if the thread was interrupted; the interrupt status is cleared
   */
  public HardenedXml.Result read(
      SnapshotFiles files, String path, int firstObject, boolean links, boolean nodes, Sink sink)
      throws InterruptedException {
    Pass pass = new Pass(firstObject, links, nodes, sink);
    HardenedXml.Result result = xml.read(files, path, pass);
    pass.ended(result.outcome());
    return result;
  }

  /**
   * The receiver of one file's events when another reader reads the file (PROJ-4's first pass, see
   * {@link GmlReader.Companion}); the same rules as {@link #read}.
   *
   * @param firstObject the number of the file's first object in the snapshot
   * @param links whether to hand on links
   * @param nodes whether to hand on nodes
   * @param sink the receiver
   * @return the receiver of the events
   */
  public FilePass pass(int firstObject, boolean links, boolean nodes, Sink sink) {
    return new Pass(firstObject, links, nodes, sink);
  }

  /** What an element is to the reader. */
  private enum Kind {
    OTHER,
    IGNORED,
    GEOMETRY_PROPERTY,
    NODE_PROPERTY,
    LINE_STRING,
    CURVE,
    SEGMENTS,
    SEGMENT,
    CIRCLE,
    COMPOSITE,
    ORIENTABLE,
    MEMBER,
    POINT,
    POS,
    POS_LIST
  }

  /** The end points collected inside one element. */
  private static final class Part {
    @Nullable GmlPosition first;
    @Nullable GmlPosition last;
    int count;
    @Nullable GeometryProblem problem;

    void reset() {
      first = null;
      last = null;
      count = 0;
      problem = null;
    }

    void fail(GeometryProblem p) {
      if (problem == null) {
        problem = p;
      }
    }

    /** Takes a child's result; {@code unit} counts the child once, else its count is added. */
    void take(Part child, boolean unit) {
      if (problem != null) {
        return;
      }
      GeometryProblem p = child.problem;
      if (p != null) {
        problem = p;
        return;
      }
      if (child.count == 0) {
        return;
      }
      if (first == null) {
        first = child.first;
      }
      last = child.last;
      count += unit ? 1 : child.count;
    }

    EndPoints endPoints() {
      GeometryProblem p = problem;
      if (p != null) {
        return EndPoints.of(p);
      }
      GmlPosition f = first;
      GmlPosition l = last;
      if (count == 0 || f == null || l == null) {
        return EndPoints.of(GeometryProblem.MISSING);
      }
      return new EndPoints(f, l, null);
    }
  }

  /** An open element. */
  private static final class Frame {
    Kind kind = Kind.OTHER;
    final Part part = new Part();
    @Nullable String srsName;
    int srsDimension;
    boolean reversed;
    boolean childSeen;
    boolean hasText;
    int line;
    int column;
    @Nullable String href;
    @Nullable String nilReason;
    boolean xsiNil;
    String prefix = "";

    void reset() {
      kind = Kind.OTHER;
      part.reset();
      srsName = null;
      srsDimension = 0;
      reversed = false;
      childSeen = false;
      hasText = false;
      line = 0;
      column = 0;
      href = null;
      nilReason = null;
      xsiNil = false;
      prefix = "";
    }
  }

  /** An open link or node. */
  private static final class Feature {
    final int depth;
    final int object;
    final boolean link;
    final boolean node;
    final int line;
    final int column;
    final QName element;
    final String gmlId;
    final @Nullable ElementPath path;
    boolean geometrySeen;
    @Nullable EndPoints geometry;
    boolean startSeen;
    boolean endSeen;
    @Nullable NodeProperty start;
    @Nullable NodeProperty end;

    /** 1 while reading the start node property, 2 the end node property, else 0. */
    int nodeProperty;

    Feature(
        int depth,
        int object,
        boolean link,
        boolean node,
        int line,
        int column,
        QName element,
        String gmlId,
        @Nullable ElementPath path) {
      this.element = element;
      this.gmlId = gmlId;
      this.depth = depth;
      this.object = object;
      this.link = link;
      this.node = node;
      this.line = line;
      this.column = column;
      this.path = path;
    }
  }

  /** The coordinates element being read: tokens are taken one by one as the text arrives. */
  private static final class Coordinates {
    final StringBuilder token = new StringBuilder();
    final StringBuilder current = new StringBuilder();
    final StringBuilder previous = new StringBuilder();
    String srsName = "";
    int dimension;
    long tokens;
    double v0;
    double v1;
    double lastV0;
    double lastV1;
    @Nullable GmlPosition first;
    long positions;
    @Nullable GeometryProblem problem;

    void start(String srs, int dim) {
      token.setLength(0);
      current.setLength(0);
      previous.setLength(0);
      srsName = srs;
      dimension = dim;
      tokens = 0;
      first = null;
      positions = 0;
      problem = null;
    }

    void text(char[] chars, int start, int length) {
      if (problem != null) {
        return;
      }
      for (int i = start; i < start + length; i++) {
        char c = chars[i];
        if (Xml.isWhitespace(c)) {
          endToken();
        } else {
          token.append(c);
        }
      }
    }

    void endToken() {
      if (token.isEmpty() || problem != null) {
        token.setLength(0);
        return;
      }
      String t = token.toString();
      token.setLength(0);
      double value = parse(t);
      if (Double.isNaN(value)) {
        problem = GeometryProblem.INVALID;
        return;
      }
      int k = (int) (tokens % dimension);
      tokens++;
      if (k == 0) {
        current.setLength(0);
        v0 = value;
      } else {
        if (k == 1) {
          v1 = value;
        }
        if (current.length() <= GmlPosition.MAX_WRITTEN) {
          current.append(' ');
        }
      }
      if (current.length() <= GmlPosition.MAX_WRITTEN) {
        current.append(t, 0, Math.min(t.length(), GmlPosition.MAX_WRITTEN + 1));
      }
      if (k == dimension - 1) {
        positions++;
        if (first == null) {
          first = position(v0, v1, current);
        } else {
          lastV0 = v0;
          lastV1 = v1;
          previous.setLength(0);
          previous.append(current);
        }
      }
    }

    private GmlPosition position(double a, double b, StringBuilder written) {
      String text =
          written.length() > GmlPosition.MAX_WRITTEN ? GmlPosition.MASK : written.toString();
      return new GmlPosition(a, b, text, srsName);
    }

    /** Ends the element; {@code exact} requires exactly one position. */
    void end(Part part, boolean exact) {
      endToken();
      if (problem == null && tokens % dimension != 0) {
        problem = GeometryProblem.INVALID;
      }
      if (problem == null && exact && positions != 1) {
        problem = GeometryProblem.INVALID;
      }
      GeometryProblem p = problem;
      if (p != null) {
        part.fail(p);
        return;
      }
      GmlPosition f = first;
      if (f == null) {
        return;
      }
      part.first = f;
      part.last = positions == 1 ? f : position(lastV0, lastV1, previous);
      part.count = (int) Math.min(Integer.MAX_VALUE, positions);
    }
  }

  /**
   * Parses an {@code xs:double} literal that is finite.
   *
   * @param t the token
   * @return the value, or NaN if the token is not such a literal
   */
  static double parse(String t) {
    int i = 0;
    int n = t.length();
    if (i < n && (t.charAt(i) == '+' || t.charAt(i) == '-')) {
      i++;
    }
    int digits = 0;
    while (i < n && isDigit(t.charAt(i))) {
      i++;
      digits++;
    }
    if (i < n && t.charAt(i) == '.') {
      i++;
      while (i < n && isDigit(t.charAt(i))) {
        i++;
        digits++;
      }
    }
    if (digits == 0) {
      return Double.NaN;
    }
    if (i < n && (t.charAt(i) == 'e' || t.charAt(i) == 'E')) {
      i++;
      if (i < n && (t.charAt(i) == '+' || t.charAt(i) == '-')) {
        i++;
      }
      int exponent = 0;
      while (i < n && isDigit(t.charAt(i))) {
        i++;
        exponent++;
      }
      if (exponent == 0) {
        return Double.NaN;
      }
    }
    if (i != n) {
      return Double.NaN;
    }
    double value = Double.parseDouble(t);
    return Double.isFinite(value) ? value : Double.NaN;
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  /** The value of {@code srsDimension}: a positive integer, else -1. */
  static int dimension(String value) {
    String v = Xml.trim(value);
    if (v.isEmpty() || v.length() > 9) {
      return -1;
    }
    int d = 0;
    for (int i = 0; i < v.length(); i++) {
      char c = v.charAt(i);
      if (!isDigit(c)) {
        return -1;
      }
      d = d * 10 + (c - '0');
    }
    return d >= 2 ? d : -1;
  }

  /** One file. */
  private final class Pass implements FilePass {
    private final boolean links;
    private final boolean nodes;
    private final Sink sink;
    private final Frame[] frames = new Frame[FRAMES];
    private final List<Feature> features = new ArrayList<>();
    private final Coordinates coordinates = new Coordinates();
    private final @Nullable ElementPaths paths;
    private int depth;
    private int nextObject;

    Pass(int firstObject, boolean links, boolean nodes, Sink sink) {
      this.links = links;
      this.nodes = nodes;
      this.sink = sink;
      this.nextObject = firstObject;
      this.paths = links ? new ElementPaths() : null;
      for (int i = 0; i < FRAMES; i++) {
        frames[i] = new Frame();
      }
    }

    @Override
    public void startElement(XMLStreamReader x, int line, int column) throws XMLStreamException {
      if (depth + 1 >= FRAMES) {
        // the guarded stream stops deeper nesting first; this only protects the frames
        throw new XMLStreamException(
            "depth",
            (Location) null,
            new StopReading(ProblemCode.LIMIT_EXCEEDED, Limit.ELEMENT_DEPTH, line, column));
      }
      ElementPaths p = paths;
      if (p != null) {
        p.start(x);
      }
      Frame parent = frames[depth];
      depth++;
      Frame frame = frames[depth];
      frame.reset();
      frame.line = line;
      frame.column = column;
      boolean firstChild = !parent.childSeen;
      parent.childSeen = true;

      String ns = x.getNamespaceURI();
      String namespace = ns == null ? "" : ns;
      String local = x.getLocalName();
      String gmlId = null;
      String srsName = null;
      String srsDimension = null;
      String orientation = null;
      for (int i = 0; i < x.getAttributeCount(); i++) {
        String attributeNs = x.getAttributeNamespace(i);
        String attribute = x.getAttributeLocalName(i);
        if (Xml.GML_32.equals(attributeNs)) {
          if (attribute.equals("id")) {
            gmlId = x.getAttributeValue(i);
          }
        } else if (Xml.XLINK.equals(attributeNs)) {
          if (attribute.equals("href")) {
            frame.href = x.getAttributeValue(i);
          }
        } else if (Xml.XSI.equals(attributeNs)) {
          if (attribute.equals("nil")) {
            String v = Xml.trim(x.getAttributeValue(i));
            frame.xsiNil = v.equals("true") || v.equals("1");
          }
        } else if (attributeNs == null || XMLConstants.NULL_NS_URI.equals(attributeNs)) {
          switch (attribute) {
            case "nilReason" -> frame.nilReason = x.getAttributeValue(i);
            case "srsName" -> srsName = Xml.trim(x.getAttributeValue(i));
            case "srsDimension" -> srsDimension = x.getAttributeValue(i);
            case "orientation" -> orientation = Xml.trim(x.getAttributeValue(i));
            default -> {
              // other attributes change nothing
            }
          }
        }
      }

      frame.kind = kind(parent, firstChild, namespace, local);
      if (frame.kind == Kind.NODE_PROPERTY) {
        String prefix = x.getPrefix();
        frame.prefix = prefix == null ? "" : prefix;
      }
      if (isGeometry(frame.kind)) {
        frame.srsName = srsName != null ? srsName : parent.srsName;
        frame.srsDimension = srsDimension != null ? dimension(srsDimension) : parent.srsDimension;
        startGeometry(frame, orientation);
      }

      if (gmlId != null) {
        int index = nextObject++;
        QName name = new QName(namespace, local);
        boolean link = links && names.linkTypes().contains(name);
        boolean node = nodes && names.nodeTypes().contains(name);
        if (link || node) {
          features.add(
              new Feature(
                  depth,
                  index,
                  link,
                  node,
                  line,
                  column,
                  name,
                  gmlId,
                  link && p != null ? p.openPath() : null));
        }
      }
    }

    /** The kind of a new element, given its parent. */
    private Kind kind(Frame parent, boolean firstChild, String namespace, String local) {
      boolean gml = Xml.GML_32.equals(namespace);
      return switch (parent.kind) {
        case IGNORED, NODE_PROPERTY, POS, POS_LIST -> Kind.IGNORED;
        case GEOMETRY_PROPERTY, MEMBER -> {
          if (!firstChild || parent.part.problem != null) {
            yield Kind.IGNORED;
          }
          boolean point =
              parent.kind == Kind.GEOMETRY_PROPERTY && !features.get(features.size() - 1).link;
          Kind k =
              point
                  ? (gml && local.equals("Point") ? Kind.POINT : Kind.IGNORED)
                  : curve(gml, local);
          if (k == Kind.IGNORED) {
            parent.part.fail(GeometryProblem.UNSUPPORTED);
          }
          yield k;
        }
        case LINE_STRING, SEGMENT, CIRCLE, POINT -> {
          if (gml && local.equals("pos")) {
            yield Kind.POS;
          }
          if (gml && local.equals("posList") && parent.kind != Kind.POINT) {
            yield Kind.POS_LIST;
          }
          if (gml
              && (local.equals("coordinates")
                  || local.equals("pointProperty")
                  || local.equals("pointRep"))) {
            parent.part.fail(GeometryProblem.UNSUPPORTED);
          }
          yield Kind.IGNORED;
        }
        case CURVE -> gml && local.equals("segments") ? Kind.SEGMENTS : Kind.IGNORED;
        case SEGMENTS -> {
          if (gml && SEGMENTS.contains(local)) {
            yield local.equals("Circle") ? Kind.CIRCLE : Kind.SEGMENT;
          }
          parent.part.fail(GeometryProblem.UNSUPPORTED);
          yield Kind.IGNORED;
        }
        case COMPOSITE -> gml && local.equals("curveMember") ? Kind.MEMBER : Kind.IGNORED;
        case ORIENTABLE -> gml && local.equals("baseCurve") ? Kind.MEMBER : Kind.IGNORED;
        case OTHER -> property(namespace, local);
      };
    }

    /** A property of the innermost open link or node, if this is a direct child of it. */
    private Kind property(String namespace, String local) {
      if (features.isEmpty()) {
        return Kind.OTHER;
      }
      Feature f = features.get(features.size() - 1);
      if (f.depth != depth - 1) {
        return Kind.OTHER;
      }
      QName name = new QName(namespace, local);
      if (f.link && name.equals(names.centreline()) && !f.geometrySeen) {
        f.geometrySeen = true;
        return Kind.GEOMETRY_PROPERTY;
      }
      if (f.node && !f.link && name.equals(names.nodeGeometry()) && !f.geometrySeen) {
        f.geometrySeen = true;
        return Kind.GEOMETRY_PROPERTY;
      }
      if (f.link && name.equals(names.startNode()) && !f.startSeen) {
        f.startSeen = true;
        f.nodeProperty = 1;
        return Kind.NODE_PROPERTY;
      }
      if (f.link && name.equals(names.endNode()) && !f.endSeen) {
        f.endSeen = true;
        f.nodeProperty = 2;
        return Kind.NODE_PROPERTY;
      }
      return Kind.OTHER;
    }

    private static Kind curve(boolean gml, String local) {
      if (!gml) {
        return Kind.IGNORED;
      }
      return switch (local) {
        case "LineString" -> Kind.LINE_STRING;
        case "Curve" -> Kind.CURVE;
        case "CompositeCurve" -> Kind.COMPOSITE;
        case "OrientableCurve" -> Kind.ORIENTABLE;
        default -> Kind.IGNORED;
      };
    }

    private static boolean isGeometry(Kind kind) {
      return switch (kind) {
        case OTHER, IGNORED, GEOMETRY_PROPERTY, NODE_PROPERTY -> false;
        default -> true;
      };
    }

    private void startGeometry(Frame frame, @Nullable String orientation) {
      switch (frame.kind) {
        case MEMBER -> {
          if (frame.href != null) {
            frame.part.fail(GeometryProblem.BY_REFERENCE);
          }
        }
        case ORIENTABLE -> {
          if (orientation != null && !orientation.equals("+")) {
            if (orientation.equals("-")) {
              frame.reversed = true;
            } else {
              frame.part.fail(GeometryProblem.INVALID);
            }
          }
        }
        case POS, POS_LIST -> {
          String srs = frame.srsName;
          int dim = frame.srsDimension;
          if (srs == null) {
            frame.part.fail(GeometryProblem.CRS_MISSING);
          } else if (dim < 0) {
            frame.part.fail(GeometryProblem.INVALID);
          } else if (dim == 0) {
            int d = dimensions.of(srs);
            if (d <= 0) {
              frame.part.fail(GeometryProblem.CRS_UNSUPPORTED);
            } else {
              dim = d;
            }
          }
          coordinates.start(srs == null ? "" : srs, Math.max(dim, 1));
          GeometryProblem p = frame.part.problem;
          if (p != null) {
            coordinates.problem = p;
          }
        }
        default -> {
          // nothing to prepare
        }
      }
    }

    @Override
    public void text(XMLStreamReader x) {
      if (depth == 0) {
        return;
      }
      Frame frame = frames[depth];
      switch (frame.kind) {
        case POS, POS_LIST ->
            coordinates.text(x.getTextCharacters(), x.getTextStart(), x.getTextLength());
        case NODE_PROPERTY, GEOMETRY_PROPERTY -> {
          if (!frame.hasText
              && !Xml.isAllWhitespace(x.getTextCharacters(), x.getTextStart(), x.getTextLength())) {
            frame.hasText = true;
          }
        }
        default -> {
          // other text is not read
        }
      }
    }

    @Override
    public void endElement(XMLStreamReader x) {
      Frame frame = frames[depth];
      Frame parent = frames[depth - 1];
      endFrame(frame, parent);
      if (!features.isEmpty() && features.get(features.size() - 1).depth == depth) {
        emit(features.remove(features.size() - 1));
      }
      depth--;
      ElementPaths p = paths;
      if (p != null) {
        p.end();
      }
    }

    private void endFrame(Frame frame, Frame parent) {
      Part part = frame.part;
      switch (frame.kind) {
        case POS -> {
          coordinates.end(part, true);
          parent.part.take(part, false);
        }
        case POS_LIST -> {
          coordinates.end(part, false);
          parent.part.take(part, false);
        }
        case LINE_STRING, SEGMENT, CIRCLE -> {
          if (part.problem == null && part.count < 2) {
            part.fail(GeometryProblem.INVALID);
          }
          if (frame.kind == Kind.CIRCLE) {
            part.last = part.first;
          }
          parent.part.take(part, true);
        }
        case POINT -> {
          if (part.problem == null && part.count != 1) {
            part.fail(GeometryProblem.INVALID);
          }
          parent.part.take(part, true);
        }
        case SEGMENTS -> parent.part.take(part, false);
        case CURVE, COMPOSITE, ORIENTABLE -> {
          if (part.problem == null && part.count == 0) {
            part.fail(GeometryProblem.INVALID);
          }
          if (frame.reversed) {
            GmlPosition f = part.first;
            part.first = part.last;
            part.last = f;
          }
          parent.part.take(part, true);
        }
        case MEMBER -> {
          if (part.problem == null && part.count == 0) {
            part.fail(GeometryProblem.INVALID);
          }
          parent.part.take(part, true);
        }
        case GEOMETRY_PROPERTY -> {
          Feature f = features.get(features.size() - 1);
          if (part.problem == null && frame.href != null) {
            part.problem = GeometryProblem.BY_REFERENCE;
          }
          f.geometry = part.endPoints();
        }
        case NODE_PROPERTY -> {
          Feature f = features.get(features.size() - 1);
          boolean isVoid =
              frame.xsiNil || (frame.nilReason != null && !frame.childSeen && !frame.hasText);
          NodeProperty property =
              new NodeProperty(frame.line, frame.column, frame.href, isVoid, frame.prefix);
          if (f.nodeProperty == 1) {
            f.start = property;
          } else {
            f.end = property;
          }
          f.nodeProperty = 0;
        }
        default -> {
          // nothing to collect
        }
      }
    }

    private void emit(Feature f) {
      EndPoints geometry = f.geometry;
      if (geometry == null) {
        geometry = EndPoints.of(GeometryProblem.MISSING);
      }
      if (f.link) {
        sink.link(
            new LinkElement(
                f.object,
                f.element,
                f.gmlId,
                f.line,
                f.column,
                Objects.requireNonNull(f.path),
                geometry,
                f.start,
                f.end));
      } else {
        sink.node(f.object, geometry);
      }
    }

    @Override
    public void ended(FileOutcome outcome) {
      if (outcome == FileOutcome.INCOMPLETE) {
        flush();
      }
    }

    /** Hands on the links and nodes still open when reading stopped, innermost first. */
    void flush() {
      for (int i = features.size() - 1; i >= 0; i--) {
        emit(features.get(i));
      }
      features.clear();
    }
  }
}
