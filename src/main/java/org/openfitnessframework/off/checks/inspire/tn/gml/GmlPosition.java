package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;

/**
 * One position of a geometry: its first two coordinates, the position as written and its CRS.
 *
 * @param first the first coordinate
 * @param second the second coordinate
 * @param written the coordinates exactly as written, separated by one space each, or {@value #MASK}
 *     if that text is longer than {@value #MAX_WRITTEN} characters; only {@code xs:double}
 *     literals, never other text
 * @param srsName the {@code srsName} in effect, without surrounding XML whitespace
 */
public record GmlPosition(double first, double second, String written, String srsName) {

  /** The placeholder of a position too long to be written. */
  public static final String MASK = "{value}";

  /** The longest position text that is kept. */
  public static final int MAX_WRITTEN = 256;

  /** Checks the components. */
  public GmlPosition {
    Objects.requireNonNull(written, "written");
    Objects.requireNonNull(srsName, "srsName");
  }
}
