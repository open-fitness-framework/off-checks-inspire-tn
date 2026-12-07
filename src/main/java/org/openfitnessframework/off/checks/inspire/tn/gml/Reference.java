package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * A reference: an {@code href} attribute in the XLink namespace, classified but never resolved.
 *
 * @param file the snapshot-relative path of its file
 * @param line the 1-based line of its element's start tag
 * @param column the 1-based column of its element's start tag
 * @param element the namespace and local name of the element that carries it
 * @param enclosingIndex the index of the nearest object among the element and its ancestors, or -1
 * @param enclosingGmlId the {@code gml:id} of that object, or {@code null}
 * @param value the value exactly as written
 * @param form the form
 * @param resolvedPath for {@link ReferenceForm#FILE} and {@link ReferenceForm#FILE_FRAGMENT} the
 *     resolved snapshot-relative path, otherwise {@code null}
 * @param listed whether {@code resolvedPath} is one of the snapshot's listed files
 * @param fragment for the fragment forms the fragment as written (not percent-decoded), otherwise
 *     {@code null}
 * @param fromIncompleteFile whether its file was read incompletely ({@link FileOutcome#INCOMPLETE})
 */
public record Reference(
    String file,
    int line,
    int column,
    QName element,
    int enclosingIndex,
    @Nullable String enclosingGmlId,
    String value,
    ReferenceForm form,
    @Nullable String resolvedPath,
    boolean listed,
    @Nullable String fragment,
    boolean fromIncompleteFile) {

  /** Checks the components. */
  public Reference {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(element, "element");
    Objects.requireNonNull(value, "value");
    Objects.requireNonNull(form, "form");
  }
}
