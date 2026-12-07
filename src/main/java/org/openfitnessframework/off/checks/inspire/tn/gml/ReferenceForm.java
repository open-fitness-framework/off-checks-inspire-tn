package org.openfitnessframework.off.checks.inspire.tn.gml;

/**
 * The form of a reference value, determined after removing leading and trailing XML whitespace.
 * Classification never resolves anything.
 */
public enum ReferenceForm {
  /** Only a non-empty fragment, e.g. {@code #RoadNode_17}. */
  LOCAL_FRAGMENT,
  /** A relative path and a non-empty fragment, resolving inside the snapshot. */
  FILE_FRAGMENT,
  /** A relative path without fragment (or with an empty one), resolving inside the snapshot. */
  FILE,
  /**
   * A relative reference resolving outside the snapshot root, including absolute paths ({@code
   * /x.gml}) and network paths ({@code //host/x}).
   */
  OUTSIDE_SNAPSHOT,
  /** An absolute URI with a non-empty fragment. */
  ABSOLUTE_FRAGMENT,
  /** An absolute URI without fragment (or with an empty one), including URNs. */
  ABSOLUTE,
  /** Empty, only whitespace, a lone {@code #}, or not a URI reference (RFC 3986). */
  INVALID
}
