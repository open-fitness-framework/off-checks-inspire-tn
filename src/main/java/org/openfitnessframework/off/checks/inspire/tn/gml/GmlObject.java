package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * An object: an element (in any namespace) that carries a GML 3.2 {@code gml:id}.
 *
 * @param index the object's number in the snapshot, in file and document order
 * @param file the snapshot-relative path of its file
 * @param line the 1-based line of its start tag
 * @param column the 1-based column of its start tag
 * @param element the element's namespace and local name
 * @param gmlId the {@code gml:id} as written
 * @param validId whether the id is a valid NCName; an invalid id is not in the id index
 * @param member whether it is a member (the root, or a direct child of a property element that is a
 *     direct child of the root); otherwise it is nested
 * @param enclosingIndex the index of the nearest enclosing object, or -1
 * @param enclosingGmlId the {@code gml:id} of the nearest enclosing object, or {@code null}
 * @param fromIncompleteFile whether its file was read incompletely ({@link FileOutcome#INCOMPLETE})
 */
public record GmlObject(
    int index,
    String file,
    int line,
    int column,
    QName element,
    String gmlId,
    boolean validId,
    boolean member,
    int enclosingIndex,
    @Nullable String enclosingGmlId,
    boolean fromIncompleteFile) {

  /** Checks the components. */
  public GmlObject {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(element, "element");
    Objects.requireNonNull(gmlId, "gmlId");
  }
}
