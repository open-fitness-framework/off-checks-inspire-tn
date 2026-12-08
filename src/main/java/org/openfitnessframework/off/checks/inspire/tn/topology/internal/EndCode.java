package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

/** Why an end of a link is not assessable (AC-6 to AC-8), in the evidence's order. */
enum EndCode {
  /** The link has no such node property, or it has neither a reference nor is void. */
  NODE_MISSING("no node reference"),
  /** The node property is void. */
  NODE_VOID("the node reference is void"),
  /** The reference is unresolved, ambiguous, invalid or not assessable in PROJ-7's sense. */
  NODE_NOT_RESOLVED("the node reference does not resolve to one object"),
  /** The reference points outside the snapshot. */
  NODE_EXTERNAL("the node reference points outside the snapshot"),
  /** The referenced object's element name is not one of the node types. */
  NODE_WRONG_TYPE("the referenced object is not of a node type"),
  /** The link or the node has no geometry. */
  GEOMETRY_MISSING("no geometry"),
  /** The link's or the node's geometry is given by reference. */
  GEOMETRY_BY_REFERENCE("geometry given by reference"),
  /** A geometry type or encoding that is not read. */
  GEOMETRY_UNSUPPORTED("geometry type or encoding not supported"),
  /** Numbers, coordinate counts or ranges that do not fit. */
  GEOMETRY_INVALID("invalid geometry"),
  /** No {@code srsName}. */
  CRS_MISSING("no srsName"),
  /** Another {@code srsName} form or a CRS that is neither built in nor in {@code projectedCrs}. */
  CRS_UNSUPPORTED("CRS not supported"),
  /** Link point and node point in different CRSs. */
  CRS_MISMATCH("link point and node point in different CRSs");

  private final String reason;

  EndCode(String reason) {
    this.reason = reason;
  }

  /**
   * The reason in a message.
   *
   * @return fixed English text
   */
  String reason() {
    return reason;
  }
}
