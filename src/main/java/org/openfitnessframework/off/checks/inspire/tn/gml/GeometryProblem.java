package org.openfitnessframework.off.checks.inspire.tn.gml;

/** Why a {@link GeometryReader} could not give the end points of a geometry. */
public enum GeometryProblem {
  /** No geometry: the property is missing, void or empty. */
  MISSING,
  /** The property, a curve member or a base curve has an {@code xlink:href} instead of content. */
  BY_REFERENCE,
  /**
   * A geometry type, curve segment type or coordinate encoding the reader does not read (for
   * example {@code gml:MultiCurve}, {@code gml:ArcByCenterPoint} or {@code gml:coordinates}).
   */
  UNSUPPORTED,
  /**
   * A number that is not an {@code xs:double} or not finite, a coordinate count that does not fit
   * the dimension, an invalid {@code srsDimension} or {@code orientation}, or too few positions.
   */
  INVALID,
  /** Coordinates without an {@code srsName} on them or on an enclosing geometry. */
  CRS_MISSING,
  /** Coordinates without {@code srsDimension} whose CRS has no known dimension. */
  CRS_UNSUPPORTED
}
