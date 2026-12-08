package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * A link object as found by a {@link GeometryReader} when it ended (or when reading its file
 * stopped).
 *
 * @param object the object's number in PROJ-4's {@link GmlSnapshot}
 * @param element the link's element name
 * @param gmlId the link's {@code gml:id} as written
 * @param line the 1-based line of its start tag
 * @param column the 1-based column of its start tag
 * @param path its path, anchored at its own {@code gml:id}
 * @param geometry the end points of its first centreline property
 * @param startNode its first start node property, or {@code null} if it has none
 * @param endNode its first end node property, or {@code null} if it has none
 */
public record LinkElement(
    int object,
    QName element,
    String gmlId,
    int line,
    int column,
    ElementPath path,
    EndPoints geometry,
    @Nullable NodeProperty startNode,
    @Nullable NodeProperty endNode) {

  /** Checks the components. */
  public LinkElement {
    Objects.requireNonNull(element, "element");
    Objects.requireNonNull(gmlId, "gmlId");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(geometry, "geometry");
  }
}
