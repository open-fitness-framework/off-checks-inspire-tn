package org.openfitnessframework.off.checks.inspire.tn.gml;

/** The stable codes of reading problems. */
public enum ProblemCode {
  /** The file does not exist, cannot be opened, is not a regular file or fails while read. */
  FILE_UNREADABLE,
  /** The file is not well-formed XML (also: empty, or not XML at all). */
  XML_NOT_WELL_FORMED,
  /** Bytes that cannot be decoded, an unsupported encoding or a contradicting byte order mark. */
  ENCODING_ERROR,
  /** The file has a {@code <!DOCTYPE …>} declaration. */
  DTD_NOT_ALLOWED,
  /** One of the fixed {@link Limit}s is exceeded. */
  LIMIT_EXCEEDED,
  /** Well-formed XML without any element or attribute in the GML 3.2 namespace. */
  NOT_GML_32,
  /** A GML 3.2 {@code gml:id} that is not a valid XML NCName. */
  INVALID_GML_ID,
  /** A {@code gml:id} used a second (or further) time in the same file. */
  DUPLICATE_GML_ID
}
