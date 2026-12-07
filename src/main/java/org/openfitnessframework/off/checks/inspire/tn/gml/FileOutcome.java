package org.openfitnessframework.off.checks.inspire.tn.gml;

/** The outcome of reading one listed file; every file gets exactly one. */
public enum FileOutcome {
  /** Well-formed XML that uses the GML 3.2 namespace, read completely. */
  READ,
  /**
   * Reading stopped at a reading problem after the root element had started; what was found before
   * it is kept and marked as coming from an incompletely read file.
   */
  INCOMPLETE,
  /** Well-formed XML without any element or attribute in the GML 3.2 namespace; nothing kept. */
  NOT_GML_32,
  /** The file could not be read at all (problem before or at the root element); nothing kept. */
  NOT_READ
}
