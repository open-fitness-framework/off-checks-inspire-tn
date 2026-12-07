package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Classifies reference values by RFC 3986 without resolving or fetching anything. Own code because
 * the main classes may not use {@code java.net}.
 */
final class UriReferences {

  /**
   * The classification of one value.
   *
   * @param form the form
   * @param resolvedPath for {@link ReferenceForm#FILE} and {@link ReferenceForm#FILE_FRAGMENT} the
   *     resolved snapshot-relative path, otherwise {@code null}
   * @param fragment the fragment as written for the fragment forms, otherwise {@code null}
   */
  record Classification(
      ReferenceForm form, @Nullable String resolvedPath, @Nullable String fragment) {}

  private static final Classification INVALID =
      new Classification(ReferenceForm.INVALID, null, null);

  private UriReferences() {}

  /**
   * Classifies a reference value.
   *
   * @param value the value as written
   * @param referencingPath the snapshot-relative path of the referencing file
   * @return the classification
   */
  static Classification classify(String value, String referencingPath) {
    String v = Xml.trim(value);
    if (v.isEmpty() || v.equals("#") || !isUriReference(v)) {
      return INVALID;
    }
    int hash = v.indexOf('#');
    String fragment = hash >= 0 ? v.substring(hash + 1) : null;
    String beforeFragment = hash >= 0 ? v.substring(0, hash) : v;
    boolean hasFragment = fragment != null && !fragment.isEmpty();
    if (schemeEnd(v) > 0) {
      return hasFragment
          ? new Classification(ReferenceForm.ABSOLUTE_FRAGMENT, null, fragment)
          : new Classification(ReferenceForm.ABSOLUTE, null, null);
    }
    int query = beforeFragment.indexOf('?');
    String path = query >= 0 ? beforeFragment.substring(0, query) : beforeFragment;
    if (path.startsWith("/")) {
      return new Classification(ReferenceForm.OUTSIDE_SNAPSHOT, null, null);
    }
    if (path.isEmpty() && query < 0) {
      // only a fragment; "#" alone was refused above
      return new Classification(ReferenceForm.LOCAL_FRAGMENT, null, fragment);
    }
    String resolved = path.isEmpty() ? referencingPath : resolve(referencingPath, path);
    if (resolved == null) {
      return new Classification(ReferenceForm.OUTSIDE_SNAPSHOT, null, null);
    }
    return hasFragment
        ? new Classification(ReferenceForm.FILE_FRAGMENT, resolved, fragment)
        : new Classification(ReferenceForm.FILE, resolved, null);
  }

  /** Resolves a relative path against the directory of the referencing file; null if outside. */
  private static @Nullable String resolve(String referencingPath, String relative) {
    List<String> segments = new ArrayList<>(List.of(referencingPath.split("/", -1)));
    segments.remove(segments.size() - 1);
    String[] parts = relative.split("/", -1);
    boolean directory = false;
    for (int i = 0; i < parts.length; i++) {
      String segment = percentDecode(parts[i]);
      boolean last = i == parts.length - 1;
      if (segment.equals(".")) {
        directory = last;
      } else if (segment.equals("..")) {
        if (segments.isEmpty()) {
          return null;
        }
        segments.remove(segments.size() - 1);
        directory = last;
      } else if (segment.isEmpty()) {
        directory = last;
      } else {
        segments.add(segment);
        directory = false;
      }
    }
    if (segments.isEmpty()) {
      return "./"; // the snapshot root itself
    }
    String joined = String.join("/", segments);
    return directory ? joined + "/" : joined;
  }

  /** Percent-decodes a path segment as UTF-8; the segment as written if that fails. */
  private static String percentDecode(String segment) {
    if (segment.indexOf('%') < 0) {
      return segment;
    }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    for (int i = 0; i < segment.length(); i++) {
      char c = segment.charAt(i);
      if (c == '%') {
        // isUriReference guarantees two hex digits
        bytes.write(
            Character.digit(segment.charAt(i + 1), 16) * 16
                + Character.digit(segment.charAt(i + 2), 16));
        i += 2;
      } else {
        bytes.write(c);
      }
    }
    try {
      return StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes.toByteArray()))
          .toString();
    } catch (CharacterCodingException e) {
      return segment;
    }
  }

  /** The index of the scheme's colon, or -1 if the value has no (valid) scheme. */
  private static int schemeEnd(String v) {
    if (v.isEmpty() || !isAlpha(v.charAt(0))) {
      return -1;
    }
    for (int i = 1; i < v.length(); i++) {
      char c = v.charAt(i);
      if (c == ':') {
        return i;
      }
      if (!(isAlpha(c) || isDigit(c) || c == '+' || c == '-' || c == '.')) {
        return -1;
      }
    }
    return -1;
  }

  /**
   * Whether a value is a URI reference (RFC 3986, section 4.1).
   *
   * @param v the value, trimmed
   * @return {@code true} if it is a URI or a relative reference
   */
  static boolean isUriReference(String v) {
    int hash = v.indexOf('#');
    if (hash >= 0 && !isQueryOrFragment(v.substring(hash + 1))) {
      return false;
    }
    String rest = hash >= 0 ? v.substring(0, hash) : v;
    int query = rest.indexOf('?');
    if (query >= 0 && !isQueryOrFragment(rest.substring(query + 1))) {
      return false;
    }
    String hier = query >= 0 ? rest.substring(0, query) : rest;
    int scheme = schemeEnd(hier);
    if (scheme > 0) {
      hier = hier.substring(scheme + 1);
    }
    String path = hier;
    if (hier.startsWith("//")) {
      int slash = hier.indexOf('/', 2);
      String authority = slash >= 0 ? hier.substring(2, slash) : hier.substring(2);
      if (!isAuthority(authority)) {
        return false;
      }
      path = slash >= 0 ? hier.substring(slash) : "";
    } else if (scheme < 0) {
      int slash = path.indexOf('/');
      String firstSegment = slash >= 0 ? path.substring(0, slash) : path;
      if (firstSegment.indexOf(':') >= 0) {
        return false;
      }
    }
    return isPath(path);
  }

  private static boolean isPath(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '%') {
        if (!isPctEncoded(s, i)) {
          return false;
        }
        i += 2;
      } else if (!(isPchar(c) || c == '/')) {
        return false;
      }
    }
    return true;
  }

  private static boolean isQueryOrFragment(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '%') {
        if (!isPctEncoded(s, i)) {
          return false;
        }
        i += 2;
      } else if (!(isPchar(c) || c == '/' || c == '?')) {
        return false;
      }
    }
    return true;
  }

  private static boolean isAuthority(String authority) {
    String hostPort = authority;
    int at = authority.indexOf('@');
    if (at >= 0) {
      if (!isComponent(authority.substring(0, at), ":")) {
        return false;
      }
      hostPort = authority.substring(at + 1);
    }
    String port;
    if (hostPort.startsWith("[")) {
      int close = hostPort.indexOf(']');
      if (close < 0 || !isIpLiteral(hostPort.substring(1, close))) {
        return false;
      }
      String after = hostPort.substring(close + 1);
      if (!after.isEmpty() && !after.startsWith(":")) {
        return false;
      }
      port = after.isEmpty() ? "" : after.substring(1);
    } else {
      int colon = hostPort.indexOf(':');
      String host = colon >= 0 ? hostPort.substring(0, colon) : hostPort;
      if (!isComponent(host, "")) {
        return false;
      }
      port = colon >= 0 ? hostPort.substring(colon + 1) : "";
    }
    for (int i = 0; i < port.length(); i++) {
      if (!isDigit(port.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  /** Unreserved, percent-encoded, sub-delims and the extra characters given. */
  private static boolean isComponent(String s, String extra) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '%') {
        if (!isPctEncoded(s, i)) {
          return false;
        }
        i += 2;
      } else if (!(isUnreserved(c) || isSubDelim(c) || extra.indexOf(c) >= 0)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isIpLiteral(String s) {
    if (!s.isEmpty() && (s.charAt(0) == 'v' || s.charAt(0) == 'V')) {
      int dot = s.indexOf('.');
      if (dot < 2 || dot == s.length() - 1) {
        return false;
      }
      for (int i = 1; i < dot; i++) {
        if (!isHexDigit(s.charAt(i))) {
          return false;
        }
      }
      String tail = s.substring(dot + 1);
      for (int i = 0; i < tail.length(); i++) {
        char c = tail.charAt(i);
        if (!(isUnreserved(c) || isSubDelim(c) || c == ':')) {
          return false;
        }
      }
      return true;
    }
    return isIpv6(s);
  }

  private static boolean isIpv6(String s) {
    int doubleColon = s.indexOf("::");
    if (doubleColon >= 0 && s.indexOf("::", doubleColon + 1) >= 0) {
      return false;
    }
    List<String> groups = new ArrayList<>();
    if (doubleColon >= 0) {
      String head = s.substring(0, doubleColon);
      String tail = s.substring(doubleColon + 2);
      if (!head.isEmpty()) {
        groups.addAll(List.of(head.split(":", -1)));
      }
      int headCount = groups.size();
      if (!tail.isEmpty()) {
        groups.addAll(List.of(tail.split(":", -1)));
      }
      return areIpv6Groups(groups, headCount < groups.size()) && units(groups) <= 7;
    }
    groups.addAll(List.of(s.split(":", -1)));
    return areIpv6Groups(groups, true) && units(groups) == 8;
  }

  private static int units(List<String> groups) {
    int units = 0;
    for (String group : groups) {
      units += group.indexOf('.') >= 0 ? 2 : 1;
    }
    return units;
  }

  /** Every group is 1 to 4 hex digits; only the last may be an IPv4 address if allowed. */
  private static boolean areIpv6Groups(List<String> groups, boolean lastMayBeIpv4) {
    for (int i = 0; i < groups.size(); i++) {
      String group = groups.get(i);
      if (i == groups.size() - 1 && lastMayBeIpv4 && group.indexOf('.') >= 0) {
        if (!isIpv4(group)) {
          return false;
        }
      } else if (group.isEmpty() || group.length() > 4 || !isHex(group)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isHex(String s) {
    for (int i = 0; i < s.length(); i++) {
      if (!isHexDigit(s.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static boolean isIpv4(String s) {
    String[] octets = s.split("\\.", -1);
    if (octets.length != 4) {
      return false;
    }
    for (String octet : octets) {
      if (octet.isEmpty() || octet.length() > 3) {
        return false;
      }
      for (int i = 0; i < octet.length(); i++) {
        if (!isDigit(octet.charAt(i))) {
          return false;
        }
      }
      if (Integer.parseInt(octet) > 255 || (octet.length() > 1 && octet.charAt(0) == '0')) {
        return false;
      }
    }
    return true;
  }

  private static boolean isPctEncoded(String s, int i) {
    return i + 2 < s.length() && isHexDigit(s.charAt(i + 1)) && isHexDigit(s.charAt(i + 2));
  }

  private static boolean isHexDigit(char c) {
    return isDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
  }

  private static boolean isPchar(char c) {
    return isUnreserved(c) || isSubDelim(c) || c == ':' || c == '@';
  }

  private static boolean isUnreserved(char c) {
    return isAlpha(c) || isDigit(c) || c == '-' || c == '.' || c == '_' || c == '~';
  }

  private static boolean isSubDelim(char c) {
    return "!$&'()*+,;=".indexOf(c) >= 0;
  }

  private static boolean isAlpha(char c) {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }
}
