package org.openfitnessframework.off.checks.inspire.tn.resolution;

/** The codes of references that do not resolve (PROJ-7 AC-8, AC-12, AC-13). */
public enum ResolutionCode {
  /** No object was found; definite. */
  TARGET_NOT_FOUND,
  /** More than one object was found. */
  AMBIGUOUS_TARGET,
  /** One object was found, but its element name is not one of the target types. */
  WRONG_TARGET_TYPE,
  /** A reference {@code path#id} whose file is not one of the snapshot's files. */
  TARGET_FILE_NOT_IN_SNAPSHOT,
  /** A reference {@code path} without fragment. */
  NO_FRAGMENT,
  /** A value that is not a URI reference (PROJ-4 form {@code INVALID}). */
  INVALID_REFERENCE,
  /** No object was found, but the target could lie in a file that was not read completely. */
  TARGET_NOT_ASSESSABLE
}
