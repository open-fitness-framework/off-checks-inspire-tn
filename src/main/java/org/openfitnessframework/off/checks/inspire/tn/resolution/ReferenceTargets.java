package org.openfitnessframework.off.checks.inspire.tn.resolution;

import org.openfitnessframework.off.checks.inspire.tn.evidence.PlainUris;
import org.openfitnessframework.off.checks.inspire.tn.gml.HardenedXml;

/**
 * How a reference appears in evidence (PROJ-7 AC-17): as written if, without its surrounding XML
 * whitespace and at most {@value #MAX_LENGTH} characters long, it is
 *
 * <ul>
 *   <li>a fragment reference: {@code #} and a valid NCName, optionally after a relative path of
 *       ASCII letters, digits, {@code .}, {@code -}, {@code _} and {@code /}; or
 *   <li>a plain absolute {@code http}, {@code https} or {@code urn} URI ({@link PlainUris}: no
 *       whitespace, user information or query), optionally followed by {@code #} and a valid
 *       NCName;
 * </ul>
 *
 * <p>and {@value #MASK} otherwise. A target is an identifier, not a description, so the producer
 * can find what is broken.
 */
public final class ReferenceTargets {

  /** The placeholder of a masked target. */
  public static final String MASK = "{value}";

  /** The longest target that stays unmasked. */
  public static final int MAX_LENGTH = PlainUris.MAX_LENGTH;

  private ReferenceTargets() {}

  /**
   * The target as it may appear in evidence.
   *
   * @param written the reference value exactly as written
   * @return the value as written, or {@value #MASK}
   */
  public static String evidence(String written) {
    return isUnmasked(ReferenceResolver.trim(written)) ? written : MASK;
  }

  /**
   * Whether a trimmed reference value may stay unmasked.
   *
   * @param value the value without surrounding whitespace
   * @return {@code true} if it may stay
   */
  static boolean isUnmasked(String value) {
    if (value.isEmpty() || value.length() > MAX_LENGTH) {
      return false;
    }
    int hash = value.indexOf('#');
    String before = hash < 0 ? value : value.substring(0, hash);
    if (hash >= 0 && !HardenedXml.isValidGmlId(value.substring(hash + 1))) {
      return false;
    }
    if (hash >= 0 && isRelativePath(before)) {
      return true;
    }
    return PlainUris.isPlainAbsoluteUri(before);
  }

  private static boolean isRelativePath(String path) {
    for (int i = 0; i < path.length(); i++) {
      char c = path.charAt(i);
      boolean ok =
          (c >= 'a' && c <= 'z')
              || (c >= 'A' && c <= 'Z')
              || (c >= '0' && c <= '9')
              || c == '.'
              || c == '-'
              || c == '_'
              || c == '/';
      if (!ok) {
        return false;
      }
    }
    return true;
  }
}
