package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Generates a synthetic TN Road dataset at test time: road links with their geometry, road nodes
 * with theirs, one form-of-way property per link and one road network, split over several files.
 * Five objects per link. With coded properties (PROJ-6), each link also gets a road surface
 * category, a traffic flow direction and an access restriction, each with its code.
 *
 * <p>The design-target layout of PROJ-10 ({@link #generate(Path, Size, long, Variant, int)}) is a
 * separate, schema-valid layout: seeded, byte-reproducible, split by feature type and region, with
 * an optional variant with planted defects. The older overloads keep their layout for the per-check
 * budget tests.
 */
public final class RoadDatasetGenerator {

  private static final String HEAD =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
          + "<wfs:FeatureCollection xmlns:wfs=\"http://www.opengis.net/wfs/2.0\""
          + " xmlns:gml=\"http://www.opengis.net/gml/3.2\""
          + " xmlns:tn-ro=\"http://inspire.ec.europa.eu/schemas/tn-ro/4.0\""
          + " xmlns:tn=\"http://inspire.ec.europa.eu/schemas/tn/4.0\""
          + " xmlns:net=\"http://inspire.ec.europa.eu/schemas/net/4.0\""
          + " xmlns:base=\"http://inspire.ec.europa.eu/schemas/base/3.3\""
          + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
          + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n";
  private static final String TAIL = "</wfs:FeatureCollection>\n";
  private static final String NAMESPACE = "https://data.example.org/tn";
  private static final Pattern FILE_PART =
      Pattern.compile("xlink:href=\"(?:links|nodes|properties)-[0-9]+\\.gml#");

  private RoadDatasetGenerator() {}

  /** The seed of every recorded PROJ-10 dataset. */
  public static final long SEED = 20261208L;

  /** The sizes of the design-target layout (PROJ-10). */
  public enum Size {
    /** 1,000 links in 2 regions: regenerated in every {@code verify} (AC-8). */
    SMALL(1_000, 2),
    /** 100,000 links in 4 regions: the scaled run in every {@code verify} (AC-9). */
    SCALED(100_000, 4),
    /** 1,000,000 links in 16 regions: the design target (AC-6). */
    FULL(1_000_000, 16);

    private final int links;
    private final int regions;

    Size(int links, int regions) {
      this.links = links;
      this.regions = regions;
    }

    /**
     * The number of road links.
     *
     * @return the links
     */
    public int links() {
      return links;
    }

    /**
     * The number of regions; each has one file per feature type.
     *
     * @return the regions
     */
    public int regions() {
      return regions;
    }

    /**
     * The name used in recorded files and on the command line.
     *
     * @return {@code small}, {@code scaled} or {@code full}
     */
    public String id() {
      return name().toLowerCase(Locale.ROOT);
    }

    /**
     * The size with that name.
     *
     * @param id {@code small}, {@code scaled} or {@code full}
     * @return the size
     * @throws IllegalArgumentException for another name
     */
    public static Size of(String id) {
      for (Size s : values()) {
        if (s.id().equals(id)) {
          return s;
        }
      }
      throw new IllegalArgumentException("unknown size " + id + " (small, scaled, full)");
    }
  }

  /** The variants of a design-target dataset. */
  public enum Variant {
    /** Valid against the TN Road bundle and every check. */
    VALID,
    /** The same dataset with planted defects in exact numbers (AC-7). */
    DEFECTS;

    /**
     * The name used in recorded files and on the command line.
     *
     * @return {@code valid} or {@code defects}
     */
    public String id() {
      return name().toLowerCase(Locale.ROOT);
    }

    /**
     * The variant with that name.
     *
     * @param id {@code valid} or {@code defects}
     * @return the variant
     * @throws IllegalArgumentException for another name
     */
    public static Variant of(String id) {
      for (Variant v : values()) {
        if (v.id().equals(id)) {
          return v;
        }
      }
      throw new IllegalArgumentException("unknown variant " + id + " (valid, defects)");
    }
  }

  /**
   * The defects planted in a dataset (all zero for {@link Variant#VALID}).
   *
   * @param wrongCodes per wrong code (a full codelist URI) the number of bound values that carry it
   * @param danglingStartNodes {@code net:startNode} references to a node that does not exist
   * @param danglingEndNodes {@code net:endNode} references to a node that does not exist
   * @param movedEnds link ends whose position lies about 1 m from their node
   * @param schemaErrors road links with one schema error each
   */
  public record Planted(
      Map<String, Long> wrongCodes,
      long danglingStartNodes,
      long danglingEndNodes,
      long movedEnds,
      long schemaErrors) {

    /** Copies the map. */
    public Planted {
      wrongCodes = Map.copyOf(wrongCodes);
    }

    /**
     * All wrong codes.
     *
     * @return the sum
     */
    public long wrongCodeTotal() {
      return wrongCodes.values().stream().mapToLong(Long::longValue).sum();
    }

    /**
     * All dangling node references.
     *
     * @return start plus end
     */
    public long danglingNodeReferences() {
      return danglingStartNodes + danglingEndNodes;
    }
  }

  /**
   * A written design-target dataset.
   *
   * @param files the snapshot-relative file names, sorted
   * @param objects per element name (e.g. {@code tn-ro:RoadLink}) the number of objects
   * @param planted the planted defects
   */
  public record Dataset(List<String> files, Map<String, Long> objects, Planted planted) {

    /** Copies the collections. */
    public Dataset {
      files = List.copyOf(files);
      objects = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(objects));
    }
  }

  /**
   * Writes the design-target layout of PROJ-10: per region one file for each of {@code
   * tn-ro:RoadLink}, {@code tn-ro:RoadNode}, {@code tn-ro:FormOfWay}, {@code
   * tn-ro:RoadSurfaceCategory}, {@code tn:TrafficFlowDirection} and {@code tn:AccessRestriction},
   * plus {@code road-network.gml} with the {@code tn:TransportNetwork}; references as {@code
   * file#id}. The bytes depend only on size, seed and variant, not on {@code threads}.
   *
   * @param dir the snapshot directory (created if missing)
   * @param size the size
   * @param seed the seed
   * @param variant valid or with planted defects
   * @param threads how many files are written at once
   * @return the files, objects and planted defects
   * @throws IOException if a file cannot be written
   */
  public static Dataset generate(Path dir, Size size, long seed, Variant variant, int threads)
      throws IOException {
    return DesignTargetLayout.write(dir, size, seed, variant, threads);
  }

  /**
   * Writes the dataset.
   *
   * @param dir the snapshot directory
   * @param links the number of road links
   * @param filesPerKind how many files the links, the nodes and the properties are each split into
   * @return the snapshot-relative paths written
   * @throws IOException if a file cannot be written
   */
  public static List<String> generate(Path dir, int links, int filesPerKind) throws IOException {
    return generate(dir, links, filesPerKind, false);
  }

  /**
   * Writes the dataset, optionally with the coded properties of PROJ-6: per link a {@code
   * tn-ro:RoadSurfaceCategory} ({@code surfaceCategory}), a {@code tn:TrafficFlowDirection} ({@code
   * tn:direction}) and a {@code tn:AccessRestriction} ({@code restriction}) in the property files,
   * all with valid codes.
   *
   * @param dir the snapshot directory
   * @param links the number of road links
   * @param filesPerKind how many files the links, the nodes and the properties are each split into
   * @param codedProperties whether to add the coded properties
   * @return the snapshot-relative paths written
   * @throws IOException if a file cannot be written
   */
  public static List<String> generate(
      Path dir, int links, int filesPerKind, boolean codedProperties) throws IOException {
    return generate(dir, links, filesPerKind, codedProperties, false);
  }

  /**
   * Writes the dataset, optionally with the coded properties of PROJ-6 and optionally with every
   * reference written as {@code #id} instead of {@code file#id} (PROJ-7: a split dataset that
   * resolves only with {@code fragmentScope} {@code snapshot}).
   *
   * @param dir the snapshot directory
   * @param links the number of road links
   * @param filesPerKind how many files the links, the nodes and the properties are each split into
   * @param codedProperties whether to add the coded properties
   * @param localFragments whether references are {@code #id} only
   * @return the snapshot-relative paths written
   * @throws IOException if a file cannot be written
   */
  public static List<String> generate(
      Path dir, int links, int filesPerKind, boolean codedProperties, boolean localFragments)
      throws IOException {
    List<String> paths = new ArrayList<>();
    int perFile = (links + filesPerKind - 1) / filesPerKind;
    for (int f = 0; f < filesPerKind; f++) {
      int from = f * perFile;
      int to = Math.min(links, from + perFile);
      paths.add(write(dir, "links-" + f + ".gml", from, to, links, perFile, Kind.LINK, false));
      paths.add(write(dir, "nodes-" + f + ".gml", from, to, links, perFile, Kind.NODE, false));
      paths.add(
          write(
              dir,
              "properties-" + f + ".gml",
              from,
              to,
              links,
              perFile,
              Kind.PROPERTY,
              codedProperties));
    }
    if (localFragments) {
      for (String path : paths) {
        Path file = dir.resolve(path);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Files.writeString(
            file, FILE_PART.matcher(text).replaceAll("xlink:href=\"#"), StandardCharsets.UTF_8);
      }
    }
    return paths;
  }

  private enum Kind {
    LINK,
    NODE,
    PROPERTY
  }

  private static String write(
      Path dir,
      String name,
      int from,
      int to,
      int links,
      int perFile,
      Kind kind,
      boolean codedProperties)
      throws IOException {
    try (BufferedWriter w = Files.newBufferedWriter(dir.resolve(name), StandardCharsets.UTF_8)) {
      w.write(HEAD);
      if (kind == Kind.PROPERTY && from == 0) {
        w.write(
            "<wfs:member><tn-ro:RoadNetwork gml:id=\"RoadNetwork_1\">"
                + "<net:inspireId><base:Identifier><base:localId>RoadNetwork_1</base:localId>"
                + "<base:namespace>"
                + NAMESPACE
                + "</base:namespace></base:Identifier></net:inspireId>"
                + "<net:geographicalName xsi:nil=\"true\" nilReason=\"other:unpopulated\"/>"
                + "</tn-ro:RoadNetwork></wfs:member>\n");
      }
      for (int i = from; i < to; i++) {
        switch (kind) {
          case LINK -> link(w, i, (i + 1) % links, perFile);
          case NODE -> node(w, i);
          case PROPERTY -> {
            property(w, i);
            if (codedProperties) {
              codedProperties(w, i);
            }
          }
        }
      }
      w.write(TAIL);
    }
    return name;
  }

  private static void inspireId(BufferedWriter w, String localId) throws IOException {
    w.write("<net:inspireId><base:Identifier><base:localId>");
    w.write(localId);
    w.write("</base:localId><base:namespace>");
    w.write(NAMESPACE);
    w.write("</base:namespace></base:Identifier></net:inspireId>");
  }

  private static void link(BufferedWriter w, int i, int next, int perFile) throws IOException {
    String id = "RoadLink_" + i;
    w.write("<wfs:member><tn-ro:RoadLink gml:id=\"" + id + "\">");
    w.write("<net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>");
    inspireId(w, id);
    w.write("<net:inNetwork xlink:href=\"properties-0.gml#RoadNetwork_1\"/>");
    w.write("<net:centrelineGeometry><gml:LineString gml:id=\"" + id + "_geom\"");
    w.write(" srsName=\"http://www.opengis.net/def/crs/EPSG/0/4258\"><gml:posList>");
    w.write(coordinates(i) + " " + coordinates(next));
    w.write("</gml:posList></gml:LineString></net:centrelineGeometry>");
    w.write("<net:fictitious>false</net:fictitious>");
    w.write("<net:startNode xlink:href=\"nodes-" + (i / perFile) + ".gml#RoadNode_" + i + "\"/>");
    w.write(
        "<net:endNode xlink:href=\"nodes-" + (next / perFile) + ".gml#RoadNode_" + next + "\"/>");
    w.write(
        "<tn-ro:direction xlink:href=\"http://inspire.ec.europa.eu/codelist/LinkDirectionValue/bothDirections\"/>");
    w.write("</tn-ro:RoadLink></wfs:member>\n");
  }

  private static void node(BufferedWriter w, int i) throws IOException {
    String id = "RoadNode_" + i;
    w.write("<wfs:member><tn-ro:RoadNode gml:id=\"" + id + "\">");
    w.write("<net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>");
    inspireId(w, id);
    w.write("<net:inNetwork xlink:href=\"properties-0.gml#RoadNetwork_1\"/>");
    w.write("<net:geometry><gml:Point gml:id=\"" + id + "_geom\"");
    w.write(" srsName=\"http://www.opengis.net/def/crs/EPSG/0/4258\"><gml:pos>");
    w.write(coordinates(i));
    w.write("</gml:pos></gml:Point></net:geometry>");
    w.write(
        "<tn-ro:formOfRoadNode xlink:href=\"http://inspire.ec.europa.eu/codelist/FormOfRoadNodeValue/junction\"/>");
    w.write("</tn-ro:RoadNode></wfs:member>\n");
  }

  private static void property(BufferedWriter w, int i) throws IOException {
    String id = "FormOfWay_" + i;
    w.write("<wfs:member><tn-ro:FormOfWay gml:id=\"" + id + "\">");
    w.write("<net:beginLifespanVersion>2026-01-01T00:00:00Z</net:beginLifespanVersion>");
    inspireId(w, id);
    w.write(
        "<net:networkRef><net:NetworkReference><net:element xlink:href=\"links-0.gml#RoadLink_");
    w.write(Integer.toString(i));
    w.write("\"/></net:NetworkReference></net:networkRef>");
    w.write(
        "<tn-ro:formOfWay xlink:href=\"http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway\"/>");
    w.write("<net:validTo nilReason=\"unknown\" xsi:nil=\"true\"/>");
    w.write("</tn-ro:FormOfWay></wfs:member>\n");
  }

  private static void codedProperties(BufferedWriter w, int i) throws IOException {
    String element =
        "<net:networkRef><net:NetworkReference><net:element xlink:href=\"links-0.gml#RoadLink_"
            + i
            + "\"/></net:NetworkReference></net:networkRef>";
    w.write("<wfs:member><tn-ro:RoadSurfaceCategory gml:id=\"RoadSurfaceCategory_" + i + "\">");
    w.write(element);
    w.write(
        "<tn-ro:surfaceCategory xlink:href=\"http://inspire.ec.europa.eu/codelist/RoadSurfaceCategoryValue/paved\"/>");
    w.write("</tn-ro:RoadSurfaceCategory></wfs:member>\n");
    w.write("<wfs:member><tn:TrafficFlowDirection gml:id=\"TrafficFlowDirection_" + i + "\">");
    w.write(element);
    w.write(
        "<tn:direction xlink:href=\"http://inspire.ec.europa.eu/codelist/LinkDirectionValue/bothDirections\"/>");
    w.write("</tn:TrafficFlowDirection></wfs:member>\n");
    w.write("<wfs:member><tn:AccessRestriction gml:id=\"AccessRestriction_" + i + "\">");
    w.write(element);
    w.write(
        "<tn:restriction xlink:href=\"http://inspire.ec.europa.eu/codelist/AccessRestrictionValue/publicAccess\"/>");
    w.write("</tn:AccessRestriction></wfs:member>\n");
  }

  private static String coordinates(int i) {
    return String.format(
        Locale.ROOT, "%.6f %.6f", 47.0 + (i % 1000) * 0.001, 6.0 + Math.floorDiv(i, 1000) * 0.001);
  }
}
