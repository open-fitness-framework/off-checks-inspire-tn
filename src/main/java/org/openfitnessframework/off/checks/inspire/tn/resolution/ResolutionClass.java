package org.openfitnessframework.off.checks.inspire.tn.resolution;

/** The class of a checked reference (PROJ-7 AC-6), with the not-assessable case of AC-13. */
public enum ResolutionClass {
  /** It points into the snapshot and reaches exactly one object of an allowed type. */
  RESOLVED,
  /** It points into the snapshot and definitely does not reach such an object. */
  UNRESOLVED,
  /**
   * Its target was not found, but could lie in a file that was not read completely ({@link
   * ResolutionCode#TARGET_NOT_ASSESSABLE}); never a failure.
   */
  NOT_ASSESSABLE,
  /** It points outside the snapshot; counted, never followed and never a failure. */
  EXTERNAL,
  /** It is not a URI reference ({@link ResolutionCode#INVALID_REFERENCE}). */
  INVALID
}
