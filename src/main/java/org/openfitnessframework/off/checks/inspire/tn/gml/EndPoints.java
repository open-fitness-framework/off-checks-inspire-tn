package org.openfitnessframework.off.checks.inspire.tn.gml;

import org.jspecify.annotations.Nullable;

/**
 * The first and last position of a geometry, or why they could not be read. For a point both are
 * the same position.
 *
 * @param first the first position, or {@code null} if there is a problem
 * @param last the last position, or {@code null} if there is a problem
 * @param problem the problem, or {@code null} if both positions were read
 */
public record EndPoints(
    @Nullable GmlPosition first, @Nullable GmlPosition last, @Nullable GeometryProblem problem) {

  /** Checks the components. */
  public EndPoints {
    if ((problem == null) != (first != null && last != null)) {
      throw new IllegalArgumentException("either both positions or a problem");
    }
  }

  /**
   * End points that could not be read.
   *
   * @param problem the problem
   * @return the end points
   */
  public static EndPoints of(GeometryProblem problem) {
    return new EndPoints(null, null, problem);
  }
}
