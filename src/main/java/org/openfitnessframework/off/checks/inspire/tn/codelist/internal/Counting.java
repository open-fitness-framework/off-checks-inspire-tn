package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import org.jspecify.annotations.Nullable;

/**
 * How a binding counts extension codes ({@code extensionValues}) or void values ({@code
 * voidValues}).
 */
enum Counting {
  /** Counted in the denominator, not in the numerator. */
  INVALID("invalid"),
  /** Counted in the numerator and the denominator. */
  VALID("valid"),
  /** Left out of numerator and denominator. */
  EXCLUDED("excluded");

  private final String json;

  Counting(String json) {
    this.json = json;
  }

  /**
   * The parameter value.
   *
   * @return the value as in the parameter schema
   */
  String json() {
    return json;
  }

  /**
   * The counting of a parameter value.
   *
   * @param value the value
   * @return the counting, or {@code null} if the value is not one
   */
  static @Nullable Counting of(String value) {
    for (Counting c : values()) {
      if (c.json.equals(value)) {
        return c;
      }
    }
    return null;
  }
}
