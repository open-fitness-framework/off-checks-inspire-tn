package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * An element of the data whose name a {@link PropertyReader} was asked for, as found when it ended.
 *
 * @param file the snapshot-relative path of its file
 * @param line the 1-based line of its start tag, or 0 if unknown
 * @param column the 1-based column of its start tag, or 0 if unknown
 * @param element its namespace and local name
 * @param parentObject the name of its parent element if the parent is an object (carries a {@code
 *     gml:id}), otherwise {@code null}
 * @param href its {@code xlink:href} exactly as written, or {@code null} if it has none
 * @param isVoid whether it is void by PROJ-4's rule: {@code xsi:nil="true"}, or empty (no child
 *     element, only whitespace text) with a {@code nilReason}
 * @param nilReason its {@code nilReason} as written, or {@code null}
 */
public record PropertyElement(
    String file,
    int line,
    int column,
    QName element,
    @Nullable QName parentObject,
    @Nullable String href,
    boolean isVoid,
    @Nullable String nilReason) {

  /** Checks the components. */
  public PropertyElement {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(element, "element");
  }

  /**
   * The {@code href} without leading and trailing XML whitespace.
   *
   * @return the trimmed value, or {@code null} if there is no {@code href}
   */
  public @Nullable String trimmedHref() {
    String h = href;
    return h == null ? null : Xml.trim(h);
  }
}
