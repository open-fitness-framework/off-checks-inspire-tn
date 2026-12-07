package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * A void property: an element with {@code xsi:nil="true"}, or an empty element (no child elements,
 * only whitespace text) with a {@code nilReason} attribute.
 *
 * @param file the snapshot-relative path of its file
 * @param line the 1-based line of its start tag
 * @param column the 1-based column of its start tag
 * @param element the element's namespace and local name
 * @param enclosingIndex the index of the nearest object among the element and its ancestors, or -1
 * @param enclosingGmlId the {@code gml:id} of that object, or {@code null}
 * @param nilReason the {@code nilReason} value as written, or {@code null}
 * @param xsiNil whether the element has {@code xsi:nil="true"}
 * @param fromIncompleteFile whether its file was read incompletely ({@link FileOutcome#INCOMPLETE})
 */
public record VoidProperty(
    String file,
    int line,
    int column,
    QName element,
    int enclosingIndex,
    @Nullable String enclosingGmlId,
    @Nullable String nilReason,
    boolean xsiNil,
    boolean fromIncompleteFile) {

  /** Checks the components. */
  public VoidProperty {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(element, "element");
  }
}
