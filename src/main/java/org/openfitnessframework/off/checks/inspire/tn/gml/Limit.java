package org.openfitnessframework.off.checks.inspire.tn.gml;

/**
 * The fixed reading limits, the same for every check. A file exactly at a limit is read normally;
 * one character, attribute or level more stops reading with {@link ProblemCode#LIMIT_EXCEEDED}.
 */
public enum Limit {
  /** Element nesting depth; the root element has depth 1. */
  ELEMENT_DEPTH(100, "element nesting depth"),
  /** Attributes on one element, namespace declarations not counted. */
  ATTRIBUTES_PER_ELEMENT(100, "attributes on one element"),
  /**
   * Length of an element name, attribute name or prefix in characters, counted per part of a
   * qualified name (prefix and local name each).
   */
  NAME_LENGTH(1000, "length of an element name, attribute name or prefix"),
  /**
   * Length of one text node or one attribute value in characters (16 MiB), counted as the parser
   * delivers it; comments and processing instructions count as text nodes.
   */
  VALUE_LENGTH(16_777_216, "length of one text node or one attribute value");

  private final int value;
  private final String description;

  Limit(int value, String description) {
    this.value = value;
    this.description = description;
  }

  /**
   * The limit itself; reaching it is allowed, exceeding it is not.
   *
   * @return the value
   */
  public int value() {
    return value;
  }

  /**
   * A short English description of what is limited.
   *
   * @return the description
   */
  public String description() {
    return description;
  }
}
