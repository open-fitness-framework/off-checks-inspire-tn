package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Generates a synthetic TN Road dataset at test time: road links with their geometry, road nodes
 * with theirs, one form-of-way property per link and one road network, split over several files.
 * Five objects per link. With coded properties (PROJ-6), each link also gets a road surface
 * category, a traffic flow direction and an access restriction, each with its code.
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
