package org.openfitnessframework.off.checks.inspire.tn.gml;

import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * What a lookup in the lean index of a {@link GmlSnapshot} found: no object, exactly one, or more
 * than one. Only the one object's number and element name are known; the object itself is not
 * stored.
 *
 * @param count 0, 1, or 2 for two or more
 * @param object the number of the one object found, else -1
 * @param element the element name of the one object found, else {@code null}
 */
public record ObjectMatch(int count, int object, @Nullable QName element) {

  /** Nothing found. */
  public static final ObjectMatch NONE = new ObjectMatch(0, -1, null);

  /** More than one object found. */
  public static final ObjectMatch SEVERAL = new ObjectMatch(2, -1, null);

  /** Checks the components. */
  public ObjectMatch {
    if (count < 0 || count > 2 || (count == 1) != (object >= 0 && element != null)) {
      throw new IllegalArgumentException("a number and a name exactly for one object");
    }
  }

  /**
   * Whether nothing was found.
   *
   * @return {@code true} if nothing was found
   */
  public boolean isEmpty() {
    return count == 0;
  }
}
