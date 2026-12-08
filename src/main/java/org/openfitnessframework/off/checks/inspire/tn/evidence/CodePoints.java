package org.openfitnessframework.off.checks.inspire.tn.evidence;

/** Comparison of strings by Unicode code points, independent of locale and platform. */
public final class CodePoints {

  private CodePoints() {}

  /**
   * Compares two strings by their code points.
   *
   * @param a one string
   * @param b another string
   * @return negative, zero or positive as {@code a} sorts before, with or after {@code b}
   */
  public static int compare(String a, String b) {
    int i = 0;
    int j = 0;
    while (i < a.length() && j < b.length()) {
      int ca = a.codePointAt(i);
      int cb = b.codePointAt(j);
      if (ca != cb) {
        return Integer.compare(ca, cb);
      }
      i += Character.charCount(ca);
      j += Character.charCount(cb);
    }
    return Integer.compare(a.length() - i, b.length() - j);
  }
}
