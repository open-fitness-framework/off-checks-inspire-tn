package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Dataset;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Planted;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;

/**
 * The design-target layout of {@link RoadDatasetGenerator} (PROJ-10): a schema-valid TN Road
 * dataset split by feature type and region, decided entirely by a seeded hash so that the bytes are
 * identical on every machine and JVM, and every file can be written on its own thread.
 *
 * <p>Per region the nodes lie on a grid (up to 250 nodes per row, about 111 m apart); every pair of
 * horizontal neighbours is linked, and a seeded selection of vertical neighbours is linked too, so
 * that there are about 0.85 nodes per link. Coordinates are integers in micro-degrees (EPSG 4258,
 * latitude first) and written with six decimals.
 */
final class DesignTargetLayout {

  /** The CRS of every geometry. */
  static final String SRS = "http://www.opengis.net/def/crs/EPSG/0/4258";

  /** The namespace of every {@code inspireId}. */
  static final String NAMESPACE = "https://data.example.org/tn";

  /** The file of the transport network object. */
  static final String NETWORK_FILE = "road-network.gml";

  /** How far a moved link end is shifted north, in micro-degrees (about 1.0 m). */
  static final int MOVE_MICRODEGREES = 9;

  /** The number of schema errors in the defect variant, whatever the size. */
  static final int SCHEMA_ERRORS = 100;

  private static final String CODELIST = "http://inspire.ec.europa.eu/codelist/";

  /** The feature types, in file order per region. */
  enum Kind {
    LINKS("road-links", "RoadLink", "tn-ro:RoadLink", 0),
    NODES("road-nodes", "RoadNode", "tn-ro:RoadNode", 0),
    FORM_OF_WAY("form-of-way", "FormOfWay", "tn-ro:FormOfWay", 1),
    SURFACE("road-surface-category", "RoadSurfaceCategory", "tn-ro:RoadSurfaceCategory", 2),
    DIRECTION("traffic-flow-direction", "TrafficFlowDirection", "tn:TrafficFlowDirection", 3),
    RESTRICTION("access-restriction", "AccessRestriction", "tn:AccessRestriction", 4);

    final String file;
    final String idPrefix;
    final String element;
    final int property; // 0 for links and nodes, else the hash tag offset of the property

    Kind(String file, String idPrefix, String element, int property) {
      this.file = file;
      this.idPrefix = idPrefix;
      this.element = element;
      this.property = property;
    }

    String fileName(int region) {
      return file + "-r" + (region < 10 ? "0" : "") + region + ".gml";
    }

    boolean isProperty() {
      return property > 0;
    }
  }

  /** A coded property of the network properties: element, codelist, valid codes, one wrong code. */
  private record Coded(String element, String codelist, List<String> valid, String wrong) {}

  private static final Map<Kind, Coded> CODED =
      Map.of(
          Kind.FORM_OF_WAY,
          new Coded(
              "tn-ro:formOfWay",
              "FormOfWayValue",
              List.of(
                  "singleCarriageway",
                  "singleCarriageway",
                  "singleCarriageway",
                  "dualCarriageway",
                  "slipRoad",
                  "motorway",
                  "serviceRoad"),
              "singelCarriageway"),
          Kind.SURFACE,
          new Coded(
              "tn-ro:surfaceCategory",
              "RoadSurfaceCategoryValue",
              List.of("paved", "paved", "paved", "unpaved"),
              "asphalt"),
          Kind.DIRECTION,
          new Coded(
              "tn:direction",
              "LinkDirectionValue",
              List.of("bothDirections", "bothDirections", "inDirection", "inOppositeDirection"),
              "bothDirection"),
          Kind.RESTRICTION,
          new Coded(
              "tn:restriction",
              "AccessRestrictionValue",
              List.of("publicAccess", "publicAccess", "publicAccess", "private", "toll"),
              "publicaccess"));

  private static final String[] NODE_FORMS = {
    "junction", "junction", "junction", "roadEnd", "pseudoNode", "roundabout"
  };

  // Hash tags: one per independent decision.
  private static final long TAG_NODE_LAT = 1;
  private static final long TAG_NODE_LON = 2;
  private static final long TAG_VERTICAL = 3;
  private static final long TAG_POSITIONS = 4;
  private static final long TAG_JITTER_LAT = 5;
  private static final long TAG_JITTER_LON = 6;
  private static final long TAG_DEFECT_ENDS = 7;
  private static final long TAG_DANGLING = 8;
  private static final long TAG_SCHEMA = 9;
  private static final long TAG_CODE = 10;
  private static final long TAG_WRONG_CODE = 20;
  private static final long TAG_NODE_FORM = 30;

  private final long seed;
  private final Size size;
  private final Region[] regions;

  private DesignTargetLayout(long seed, Size size, Variant variant) {
    this.seed = seed;
    this.size = size;
    int count = size.regions();
    long n = size.links();
    long perType = n / 1000;
    long danglingTotal = n / 1000;
    long movedTotal = n / 1000;
    regions = new Region[count];
    for (int r = 0; r < count; r++) {
      int links = (int) share(n, count, r);
      regions[r] =
          new Region(
              this,
              r,
              links,
              variant == Variant.DEFECTS ? (int) share(danglingTotal, count, r) : 0,
              variant == Variant.DEFECTS ? (int) share(movedTotal, count, r) : 0,
              variant == Variant.DEFECTS ? (int) share(SCHEMA_ERRORS, count, r) : 0,
              variant == Variant.DEFECTS ? (int) share(perType, count, r) : 0);
    }
  }

  /** The part of a total that falls to one of {@code parts} parts: equal, remainder first. */
  static long share(long total, int parts, int index) {
    return total / parts + (index < total % parts ? 1 : 0);
  }

  /**
   * Writes the dataset.
   *
   * @param dir the snapshot directory
   * @param size the size
   * @param seed the seed
   * @param variant valid or with planted defects
   * @param threads how many files are written at once
   * @return what was written
   * @throws IOException if a file cannot be written
   */
  static Dataset write(Path dir, Size size, long seed, Variant variant, int threads)
      throws IOException {
    DesignTargetLayout layout = new DesignTargetLayout(seed, size, variant);
    Files.createDirectories(dir);
    List<String> files = new ArrayList<>();
    List<Task> tasks = new ArrayList<>();
    files.add(NETWORK_FILE);
    tasks.add(() -> layout.writeNetwork(dir.resolve(NETWORK_FILE)));
    for (Region region : layout.regions) {
      for (Kind kind : Kind.values()) {
        String name = kind.fileName(region.index);
        files.add(name);
        tasks.add(() -> region.write(kind, dir.resolve(name)));
      }
    }
    ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads));
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (Task task : tasks) {
        futures.add(
            pool.submit(() -> {
              task.run();
              return null;
            }));
      }
      for (Future<?> f : futures) {
        f.get();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("generation interrupted", e);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof IOException io) {
        throw io;
      }
      throw new IOException("generation failed", e.getCause());
    } finally {
      pool.shutdownNow();
    }
    files.sort(null);
    return new Dataset(files, layout.objects(), layout.planted());
  }

  /** One file to write. */
  private interface Task {
    void run() throws IOException;
  }

  private Map<String, Long> objects() {
    Map<String, Long> objects = new LinkedHashMap<>();
    for (Kind kind : Kind.values()) {
      long count = 0;
      for (Region r : regions) {
        count += kind == Kind.NODES ? r.nodes : r.links;
      }
      objects.put(kind.element, count);
    }
    objects.put("tn:TransportNetwork", 1L);
    return objects;
  }

  private Planted planted() {
    long dangling = 0;
    long danglingStart = 0;
    long moved = 0;
    long schema = 0;
    long wrongPerType = 0;
    for (Region r : regions) {
      dangling += r.dangling;
      danglingStart += r.danglingStart;
      moved += r.moved;
      schema += r.schemaErrors;
      wrongPerType += r.wrongCodes;
    }
    Map<String, Long> wrong = new LinkedHashMap<>();
    for (Kind kind : List.of(Kind.FORM_OF_WAY, Kind.SURFACE, Kind.DIRECTION, Kind.RESTRICTION)) {
      Coded c = Objects2.get(CODED, kind);
      wrong.put(CODELIST + c.codelist + "/" + c.wrong, wrongPerType);
    }
    return new Planted(wrong, danglingStart, dangling - danglingStart, moved, schema);
  }

  // ---- hashing ------------------------------------------------------------------------------

  /** SplitMix64's finalizer. */
  static long mix(long z) {
    z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
    z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
    return z ^ (z >>> 31);
  }

  private static final long GOLDEN = 0x9e3779b97f4a7c15L;

  long hash(long tag, long region, long index) {
    return mix(mix(mix(seed + tag * GOLDEN) + region * GOLDEN) + index * GOLDEN);
  }

  /** A number in {@code [0, bound)}. */
  int pick(long tag, long region, long index, int bound) {
    return (int) Long.remainderUnsigned(hash(tag, region, index), bound);
  }

  /** A number in {@code [0, 1)}. */
  double uniform(long tag, long region, long index) {
    return (hash(tag, region, index) >>> 11) * 0x1.0p-53;
  }

  /**
   * Selects exactly {@code k} of {@code n} items (selection sampling): item {@code i} is chosen
   * with probability (still needed) / (still left).
   */
  boolean[] select(long tag, int region, int n, int k) {
    boolean[] chosen = new boolean[n];
    int needed = k;
    for (int i = 0; i < n && needed > 0; i++) {
      if (uniform(tag, region, i) * (n - i) < needed) {
        chosen[i] = true;
        needed--;
      }
    }
    return chosen;
  }

  // ---- writing ------------------------------------------------------------------------------

  private void writeNetwork(Path file) throws IOException {
    try (Out out = new Out(file)) {
      head(out, 1);
      out.text("  <wfs:member>\n    <tn:TransportNetwork gml:id=\"RoadNetwork\">\n");
      out.text("      <tn:inspireId>\n");
      identifier(out, "        ", "RoadNetwork");
      out.text("      </tn:inspireId>\n");
      out.text("      <tn:typeOfTransport>road</tn:typeOfTransport>\n");
      out.text("    </tn:TransportNetwork>\n  </wfs:member>\n");
      out.text("</wfs:FeatureCollection>\n");
    }
  }

  static void head(Out out, long members) throws IOException {
    out.text(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\""
            + " xmlns:gml=\"http://www.opengis.net/gml/3.2\""
            + " xmlns:tn-ro=\"http://inspire.ec.europa.eu/schemas/tn-ro/4.0\""
            + " xmlns:tn=\"http://inspire.ec.europa.eu/schemas/tn/4.0\""
            + " xmlns:net=\"http://inspire.ec.europa.eu/schemas/net/4.0\""
            + " xmlns:base=\"http://inspire.ec.europa.eu/schemas/base/3.3\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n"
            + "    timeStamp=\"2026-01-01T00:00:00Z\" numberMatched=\"");
    out.number(members);
    out.text("\" numberReturned=\"");
    out.number(members);
    out.text("\">\n");
  }

  static void identifier(Out out, String indent, String localId) throws IOException {
    out.text(indent).text("<base:Identifier>\n");
    out.text(indent).text("  <base:localId>").text(localId).text("</base:localId>\n");
    out.text(indent).text("  <base:namespace>" + NAMESPACE + "</base:namespace>\n");
    out.text(indent).text("</base:Identifier>\n");
  }

  /** One region: its grid of nodes, its links and its planted defects. */
  private static final class Region {
    final DesignTargetLayout layout;
    final int index;
    final int links;
    final int nodes;
    final int width;
    final int[] start;
    final int[] end;
    final long latOrigin;
    final long lonOrigin;
    // defects
    final byte[] endDefect; // per end (2 per link): 0 none, 1 dangling, 2 moved
    final boolean[] schemaDefect;
    final Map<Kind, boolean[]> wrongCode = new EnumMap<>(Kind.class); // per link
    final int dangling;
    final int danglingStart;
    final int moved;
    final int schemaErrors;
    final int wrongCodes;

    Region(
        DesignTargetLayout layout,
        int index,
        int links,
        int dangling,
        int moved,
        int schemaErrors,
        int wrongCodes) {
      this.layout = layout;
      this.index = index;
      this.links = links;
      this.nodes = (links * 17 + 10) / 20;
      this.width = Math.max(2, Math.min(250, nodes / 4));
      int columns = (int) Math.ceil(Math.sqrt(layout.size.regions()));
      this.latOrigin = 47_000_000L + (long) (index / columns) * 500_000L;
      this.lonOrigin = 5_000_000L + (long) (index % columns) * 1_000_000L;
      this.start = new int[links];
      this.end = new int[links];
      int k = 0;
      for (int j = 0; j + 1 < nodes && k < links; j++) {
        if (j % width != width - 1) {
          start[k] = j;
          end[k] = j + 1;
          k++;
        }
      }
      int horizontal = k;
      int candidates = nodes - width;
      if (links - horizontal > candidates) {
        throw new IllegalStateException("region " + index + " cannot hold " + links + " links");
      }
      boolean[] vertical = layout.select(TAG_VERTICAL, index, candidates, links - horizontal);
      for (int j = 0; j < candidates; j++) {
        if (vertical[j]) {
          start[k] = j;
          end[k] = j + width;
          k++;
        }
      }
      if (k != links) {
        throw new IllegalStateException("region " + index + ": " + k + " links, not " + links);
      }
      this.dangling = dangling;
      this.moved = moved;
      this.schemaErrors = schemaErrors;
      this.wrongCodes = wrongCodes;
      this.endDefect = new byte[2 * links];
      boolean[] defective = layout.select(TAG_DEFECT_ENDS, index, 2 * links, dangling + moved);
      boolean[] which = layout.select(TAG_DANGLING, index, dangling + moved, dangling);
      int seen = 0;
      int startDangling = 0;
      for (int e = 0; e < 2 * links; e++) {
        if (defective[e]) {
          boolean isDangling = which[seen++];
          endDefect[e] = (byte) (isDangling ? 1 : 2);
          if (isDangling && e % 2 == 0) {
            startDangling++;
          }
        }
      }
      this.danglingStart = startDangling;
      this.schemaDefect = layout.select(TAG_SCHEMA, index, links, schemaErrors);
      for (Kind kind : Kind.values()) {
        if (kind.isProperty()) {
          wrongCode.put(
              kind, layout.select(TAG_WRONG_CODE + kind.property, index, links, wrongCodes));
        }
      }
    }

    long nodeLat(int j) {
      return latOrigin
          + (long) (j / width) * 1000L
          + layout.pick(TAG_NODE_LAT, index, j, 301)
          - 150;
    }

    long nodeLon(int j) {
      return lonOrigin
          + (long) (j % width) * 1500L
          + layout.pick(TAG_NODE_LON, index, j, 401)
          - 200;
    }

    String id(Kind kind, int i) {
      return kind.idPrefix + "_" + index + "_" + i;
    }

    void write(Kind kind, Path file) throws IOException {
      try (Out out = new Out(file)) {
        head(out, kind == Kind.NODES ? nodes : links);
        if (kind == Kind.NODES) {
          for (int j = 0; j < nodes; j++) {
            node(out, j);
          }
        } else if (kind == Kind.LINKS) {
          for (int k = 0; k < links; k++) {
            link(out, k);
          }
        } else {
          for (int k = 0; k < links; k++) {
            property(out, kind, k);
          }
        }
        out.text("</wfs:FeatureCollection>\n");
      }
    }

    private void common(Out out, String id) throws IOException {
      out.text("      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>\n");
      out.text("      <net:inspireId>\n");
      identifier(out, "        ", id);
      out.text("      </net:inspireId>\n");
      out.text("      <net:inNetwork xlink:href=\"" + NETWORK_FILE + "#RoadNetwork\"/>\n");
    }

    private void node(Out out, int j) throws IOException {
      String id = id(Kind.NODES, j);
      out.text("  <wfs:member>\n    <tn-ro:RoadNode gml:id=\"").text(id).text("\">\n");
      common(out, id);
      out.text("      <net:geometry>\n        <gml:Point gml:id=\"").text(id);
      out.text("_geom\" srsName=\"" + SRS + "\">\n          <gml:pos>");
      out.micro(nodeLat(j)).text(" ").micro(nodeLon(j));
      out.text("</gml:pos>\n        </gml:Point>\n      </net:geometry>\n");
      out.text("      <tn:validFrom>2020-01-01T00:00:00Z</tn:validFrom>\n");
      out.text("      <tn-ro:formOfRoadNode xlink:href=\"" + CODELIST + "FormOfRoadNodeValue/");
      out.text(NODE_FORMS[layout.pick(TAG_NODE_FORM, index, j, NODE_FORMS.length)]);
      out.text("\"/>\n    </tn-ro:RoadNode>\n  </wfs:member>\n");
    }

    private void link(Out out, int k) throws IOException {
      String id = id(Kind.LINKS, k);
      out.text("  <wfs:member>\n    <tn-ro:RoadLink gml:id=\"").text(id).text("\"");
      if (schemaDefect[k]) {
        out.text(" version=\"2\"");
      }
      out.text(">\n");
      common(out, id);
      out.text("      <net:centrelineGeometry>\n        <gml:LineString gml:id=\"").text(id);
      out.text("_geom\" srsName=\"" + SRS + "\">\n          <gml:posList srsDimension=\"2\">");
      int a = start[k];
      int b = end[k];
      long aLat = nodeLat(a);
      long aLon = nodeLon(a);
      long bLat = nodeLat(b);
      long bLon = nodeLon(b);
      int positions = 2 + layout.pick(TAG_POSITIONS, index, k, 21);
      for (int p = 0; p < positions; p++) {
        long lat;
        long lon;
        if (p == 0) {
          lat = aLat + (endDefect[2 * k] == 2 ? MOVE_MICRODEGREES : 0);
          lon = aLon;
        } else if (p == positions - 1) {
          lat = bLat + (endDefect[2 * k + 1] == 2 ? MOVE_MICRODEGREES : 0);
          lon = bLon;
        } else {
          long t = (long) k * 32 + p;
          lat =
              aLat
                  + (bLat - aLat) * p / (positions - 1)
                  + layout.pick(TAG_JITTER_LAT, index, t, 81)
                  - 40;
          lon =
              aLon
                  + (bLon - aLon) * p / (positions - 1)
                  + layout.pick(TAG_JITTER_LON, index, t, 81)
                  - 40;
        }
        if (p > 0) {
          out.text(" ");
        }
        out.micro(lat).text(" ").micro(lon);
      }
      out.text("</gml:posList>\n        </gml:LineString>\n      </net:centrelineGeometry>\n");
      out.text("      <net:fictitious>false</net:fictitious>\n");
      nodeReference(out, "net:endNode", b, 2 * k + 1);
      nodeReference(out, "net:startNode", a, 2 * k);
      out.text("      <tn:validFrom>2020-01-01T00:00:00Z</tn:validFrom>\n");
      out.text("    </tn-ro:RoadLink>\n  </wfs:member>\n");
    }

    private void nodeReference(Out out, String element, int node, int endIndex) throws IOException {
      out.text("      <").text(element).text(" xlink:href=\"").text(Kind.NODES.fileName(index));
      out.text("#");
      // A dangling reference names a node number past the region's last node.
      out.text(id(Kind.NODES, endDefect[endIndex] == 1 ? nodes + endIndex : node));
      out.text("\"/>\n");
    }

    private void property(Out out, Kind kind, int k) throws IOException {
      String id = id(kind, k);
      Coded coded = Objects2.get(CODED, kind);
      out.text("  <wfs:member>\n    <").text(kind.element).text(" gml:id=\"").text(id);
      out.text("\">\n      <net:networkRef>\n        <net:NetworkReference>\n");
      out.text("          <net:element xlink:href=\"").text(Kind.LINKS.fileName(index));
      out.text("#").text(id(Kind.LINKS, k)).text("\"/>\n");
      out.text("        </net:NetworkReference>\n      </net:networkRef>\n");
      out.text("      <net:inspireId>\n");
      identifier(out, "        ", id);
      out.text("      </net:inspireId>\n");
      out.text("      <net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>\n");
      out.text("      <tn:validFrom>2020-01-01T00:00:00Z</tn:validFrom>\n");
      out.text("      <").text(coded.element).text(" xlink:href=\"" + CODELIST);
      out.text(coded.codelist).text("/");
      if (Objects2.get(wrongCode, kind)[k]) {
        out.text(coded.wrong);
      } else {
        out.text(
            coded.valid.get(layout.pick(TAG_CODE + kind.property, index, k, coded.valid.size())));
      }
      out.text("\"/>\n    </").text(kind.element).text(">\n  </wfs:member>\n");
    }
  }

  /** Map lookups that fail loudly instead of returning null. */
  private static final class Objects2 {
    static <K, V> V get(Map<K, V> map, K key) {
      V v = map.get(key);
      if (v == null) {
        throw new IllegalStateException("no entry for " + key);
      }
      return v;
    }
  }

  /** A fast ASCII writer with integer formatting; the dataset is pure ASCII. */
  static final class Out implements AutoCloseable {
    private final OutputStream stream;
    private final byte[] buffer = new byte[1 << 20];
    private int used;

    Out(Path file) throws IOException {
      this.stream = Files.newOutputStream(file);
    }

    Out text(String s) throws IOException {
      int n = s.length();
      if (n > buffer.length - used) {
        flush();
        if (n > buffer.length) {
          stream.write(s.getBytes(StandardCharsets.US_ASCII));
          return this;
        }
      }
      for (int i = 0; i < n; i++) {
        buffer[used++] = (byte) s.charAt(i);
      }
      return this;
    }

    Out number(long value) throws IOException {
      return text(Long.toString(value));
    }

    /** Micro-degrees with six decimals, e.g. 47123456 → {@code 47.123456}. */
    Out micro(long value) throws IOException {
      if (buffer.length - used < 24) {
        flush();
      }
      long v = value;
      if (v < 0) {
        buffer[used++] = '-';
        v = -v;
      }
      String whole = Long.toString(v / 1_000_000L);
      for (int i = 0; i < whole.length(); i++) {
        buffer[used++] = (byte) whole.charAt(i);
      }
      buffer[used++] = '.';
      long frac = v % 1_000_000L;
      for (long d = 100_000L; d > 0; d /= 10) {
        buffer[used++] = (byte) ('0' + (frac / d) % 10);
      }
      return this;
    }

    private void flush() throws IOException {
      stream.write(buffer, 0, used);
      used = 0;
    }

    @Override
    public void close() throws IOException {
      try {
        flush();
      } finally {
        stream.close();
      }
    }
  }
}
