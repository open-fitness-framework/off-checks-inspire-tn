package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * The English group messages. A value from the data stays only where the spec allows it: an
 * offending code or a {@code nilReason} that is a plain absolute URI (AC-17), and the five standard
 * {@code nilReason}s (AC-18); anything else is {@code {value}}. The codelist id, the extensibility
 * and item ids come from the pinned snapshot and stay.
 */
final class Messages {

  /** The placeholder of a masked value. */
  static final String VALUE = "{value}";

  /** The longest code that stays unmasked. */
  static final int MAX_URI_LENGTH = 256;

  private static final List<String> NIL_REASONS =
      List.of("inapplicable", "missing", "template", "unknown", "withheld");

  private Messages() {}

  /** A code that is in no item of a codelist (or in one whose status counts as not in it). */
  static String notInCodelist(String code, Codelist codelist) {
    return "'" + code(code) + "' is not in codelist '" + codelist.id() + "'";
  }

  /** A code of a retired item; the code is an item id of the snapshot. */
  static String retired(String code, Codelist codelist) {
    return "'" + code + "' is retired in codelist '" + codelist.id() + "'";
  }

  /** A code of a superseded item; the code is an item id of the snapshot. */
  static String superseded(String code, Codelist codelist) {
    return "'" + code + "' is superseded in codelist '" + codelist.id() + "'";
  }

  /** A code outside an extensible codelist. */
  static String extension(String code, Codelist codelist) {
    return "'"
        + code(code)
        + "' is not in codelist '"
        + codelist.id()
        + "', whose extensibility is '"
        + codelist.extensibility()
        + "'";
  }

  /** A void value. */
  static String voidValue(@Nullable String nilReason) {
    if (nilReason == null) {
      return "The value is void without nilReason";
    }
    return "The value is void with nilReason '" + nilReason(nilReason) + "'";
  }

  /** A bound property without href that is not void. */
  static String notAReference() {
    return "The property has no xlink:href and is not void";
  }

  /** The code as it may appear in a message. */
  static String code(String code) {
    return isPlainAbsoluteUri(code) ? code : VALUE;
  }

  /** The nilReason as it may appear in a message. */
  static String nilReason(String nilReason) {
    if (NIL_REASONS.contains(nilReason) || isPlainAbsoluteUri(nilReason)) {
      return nilReason;
    }
    return VALUE;
  }

  /**
   * Whether a value is a plain absolute URI: scheme {@code http}, {@code https} (with an authority)
   * or {@code urn} ({@code urn:<nid>:<nss>}), at most {@value #MAX_URI_LENGTH} characters, only RFC
   * 3986 characters with valid percent escapes, and no whitespace, user information ({@code @}),
   * query ({@code ?}) or fragment ({@code #}).
   *
   * @param value the value
   * @return {@code true} if it may stay unmasked
   */
  static boolean isPlainAbsoluteUri(String value) {
    if (value.isEmpty() || value.length() > MAX_URI_LENGTH) {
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
