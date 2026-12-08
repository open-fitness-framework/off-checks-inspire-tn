package org.openfitnessframework.off.checks.inspire.tn.evidence;

import java.util.Locale;

/**
 * The rule under which a URI taken from the data may stay unmasked in evidence: a plain absolute
 * URI is an identifier, not a description (PROJ-6 AC-17, PROJ-7 AC-17).
 */
public final class PlainUris {

  /** The longest value that stays unmasked. */
  public static final int MAX_LENGTH = 256;

  private PlainUris() {}

  /**
   * Whether a value is a plain absolute URI: scheme {@code http}, {@code https} (with an authority)
   * or {@code urn} ({@code urn:<nid>:<nss>}), at most {@value #MAX_LENGTH} characters, only RFC
   * 3986 characters with valid percent escapes, and no whitespace, user information ({@code @}),
   * query ({@code ?}) or fragment ({@code #}).
   *
   * @param value the value
   * @return {@code true} if it may stay unmasked
   */
  public static boolean isPlainAbsoluteUri(String value) {
    if (value.isEmpty() || value.length() > MAX_LENGTH) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '%') {
        if (i + 2 >= value.length() || !isHex(value.charAt(i + 1)) || !isHex(value.charAt(i + 2))) {
          return false;
        }
      } else if (!isAllowed(c)) {
        return false;
      }
    }
    int colon = value.indexOf(':');
    if (colon < 0) {
      return false;
    }
    String scheme = value.substring(0, colon).toLowerCase(Locale.ROOT);
    String rest = value.substring(colon + 1);
    return switch (scheme) {
      case "http", "https" -> rest.startsWith("//") && hasHost(rest.substring(2));
      case "urn" -> isUrnBody(rest);
      default -> false;
    };
  }

  private static boolean hasHost(String afterSlashes) {
    int end = afterSlashes.indexOf('/');
    String authority = end < 0 ? afterSlashes : afterSlashes.substring(0, end);
    int port = authority.lastIndexOf(':');
    String host = port < 0 || authority.endsWith("]") ? authority : authority.substring(0, port);
    return !host.isEmpty();
  }

  private static boolean isUrnBody(String rest) {
    int colon = rest.indexOf(':');
    if (colon < 1 || colon > 32 || colon == rest.length() - 1) {
      return false;
    }
    for (int i = 0; i < colon; i++) {
      char c = rest.charAt(i);
      boolean alnum = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
      if (!alnum && !(c == '-' && i > 0)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isHex(char c) {
    return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
  }

  /** RFC 3986 unreserved and reserved characters without {@code @}, {@code ?} and {@code #}. */
  private static boolean isAllowed(char c) {
    if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
      return true;
    }
    return "-._~:/[]!$&'()*+,;=".indexOf(c) >= 0;
  }
}
