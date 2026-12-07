package org.openfitnessframework.off.checks.inspire.tn.gml;

/** Small XML helpers: whitespace, NCNames, code-point order. */
final class Xml {

  /** The GML 3.2 namespace. */
  static final String GML_32 = "http://www.opengis.net/gml/3.2";

  /** The XLink namespace. */
  static final String XLINK = "http://www.w3.org/1999/xlink";

  /** The XML Schema instance namespace. */
  static final String XSI = "http://www.w3.org/2001/XMLSchema-instance";

  private Xml() {}

  /**
   * Whether a character is XML whitespace (space, tab, CR, LF).
   *
   * @param c the character
   * @return {@code true} for XML whitespace
   */
  static boolean isWhitespace(int c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r';
  }

  /**
   * Removes leading and trailing XML whitespace.
   *
   * @param s the string
   * @return the trimmed string
   */
  static String trim(String s) {
    int start = 0;
    int end = s.length();
    while (start < end && isWhitespace(s.charAt(start))) {
      start++;
    }
    while (end > start && isWhitespace(s.charAt(end - 1))) {
      end--;
    }
    return s.substring(start, end);
  }

  /**
   * Whether characters are all XML whitespace.
   *
   * @param chars the characters
   * @param start the first index
   * @param length the number of characters
   * @return {@code true} if every character is XML whitespace
   */
  static boolean isAllWhitespace(char[] chars, int start, int length) {
    for (int i = start; i < start + length; i++) {
      if (!isWhitespace(chars[i])) {
        return false;
      }
    }
    return true;
  }

  /**
   * Whether a string is an XML NCName (XML 1.0 fifth edition names without colon).
   *
   * @param s the string
   * @return {@code true} for a valid NCName
   */
  static boolean isNcName(String s) {
    if (s.isEmpty()) {
      return false;
    }
    int i = 0;
    boolean first = true;
    while (i < s.length()) {
      int cp = s.codePointAt(i);
      if (first ? !isNameStartChar(cp) : !isNameChar(cp)) {
        return false;
      }
      first = false;
      i += Character.charCount(cp);
    }
    return true;
  }

  private static boolean isNameStartChar(int c) {
    return (c >= 'A' && c <= 'Z')
        || c == '_'
        || (c >= 'a' && c <= 'z')
        || (c >= 0xC0 && c <= 0xD6)
        || (c >= 0xD8 && c <= 0xF6)
        || (c >= 0xF8 && c <= 0x2FF)
        || (c >= 0x370 && c <= 0x37D)
        || (c >= 0x37F && c <= 0x1FFF)
        || (c >= 0x200C && c <= 0x200D)
        || (c >= 0x2070 && c <= 0x218F)
        || (c >= 0x2C00 && c <= 0x2FEF)
        || (c >= 0x3001 && c <= 0xD7FF)
        || (c >= 0xF900 && c <= 0xFDCF)
        || (c >= 0xFDF0 && c <= 0xFFFD)
        || (c >= 0x10000 && c <= 0xEFFFF);
  }

  private static boolean isNameChar(int c) {
    return isNameStartChar(c)
        || c == '-'
        || c == '.'
        || (c >= '0' && c <= '9')
        || c == 0xB7
        || (c >= 0x300 && c <= 0x36F)
        || (c >= 0x203F && c <= 0x2040);
  }

  /**
   * Compares two strings by Unicode code points.
   *
   * @param a the first string
   * @param b the second string
   * @return negative, zero or positive as {@code a} sorts before, equal to or after {@code b}
   */
  static int compareCodePoints(String a, String b) {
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
