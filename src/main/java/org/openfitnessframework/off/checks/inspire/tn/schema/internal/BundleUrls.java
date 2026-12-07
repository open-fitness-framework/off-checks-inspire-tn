package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * URLs of schemas and their keys in a schema bundle: {@code <host>/<path>} without the scheme, the
 * host in lower case, {@code http} and {@code https} leading to the same key. Relative locations
 * are resolved with RFC 3986 section 5.2 (own code: {@code java.net} is not allowed in the checks).
 */
final class BundleUrls {

  private BundleUrls() {}

  /**
   * The bundle key of an absolute {@code http} or {@code https} URL.
   *
   * @param url the URL
   * @return the key, or {@code null} if the URL is not an absolute {@code http} or {@code https}
   *     URL with a host, or has a query
   */
  static @Nullable String key(String url) {
    Parts p = Parts.parse(url);
    if (p == null || !isHttp(p.scheme) || p.authority == null || p.authority.isEmpty()) {
      return null;
    }
    if (p.query != null) {
      return null;
    }
    return p.authority.toLowerCase(Locale.ROOT) + removeDotSegments(p.path);
  }

  /**
   * The canonical URL of a bundle key: {@code https://<key>}, used as the system id of every
   * schema, so that one schema is loaded once.
   *
   * @param key the key
   * @return the URL
   */
  static String canonical(String key) {
    return "https://" + key;
  }

  /**
   * Resolves a location against the URL of the schema that contains it (RFC 3986 section 5.2.2).
   *
   * @param base an absolute URL
   * @param reference the location as written
   * @return the absolute URL without fragment, or {@code null} if it cannot be resolved
   */
  static @Nullable String resolve(@Nullable String base, String reference) {
    Parts r = Parts.parse(reference);
    if (r == null) {
      return null;
    }
    String scheme;
    String authority;
    String path;
    String query;
    if (r.scheme != null) {
      scheme = r.scheme;
      authority = r.authority;
      path = removeDotSegments(r.path);
      query = r.query;
    } else {
      Parts b = base == null ? null : Parts.parse(base);
      if (b == null || b.scheme == null) {
        return null;
      }
      scheme = b.scheme;
      if (r.authority != null) {
        authority = r.authority;
        path = removeDotSegments(r.path);
        query = r.query;
      } else {
        authority = b.authority;
        if (r.path.isEmpty()) {
          path = b.path;
          query = r.query != null ? r.query : b.query;
        } else {
          if (r.path.startsWith("/")) {
            path = removeDotSegments(r.path);
          } else {
            path = removeDotSegments(merge(b, r.path));
          }
          query = r.query;
        }
      }
    }
    StringBuilder sb = new StringBuilder(scheme).append(':');
    if (authority != null) {
      sb.append("//").append(authority);
    }
    sb.append(path);
    if (query != null) {
      sb.append('?').append(query);
    }
    return sb.toString();
  }

  private static String merge(Parts base, String path) {
    if (base.authority != null && base.path.isEmpty()) {
      return "/" + path;
    }
    int slash = base.path.lastIndexOf('/');
    return slash < 0 ? path : base.path.substring(0, slash + 1) + path;
  }

  /** RFC 3986 section 5.2.4. */
  static String removeDotSegments(String path) {
    if (!path.contains(".")) {
      return path;
    }
    String[] segments = path.split("/", -1);
    List<String> out = new ArrayList<>();
    boolean absolute = path.startsWith("/");
    for (int i = absolute ? 1 : 0; i < segments.length; i++) {
      String s = segments[i];
      boolean last = i == segments.length - 1;
      if (s.equals(".")) {
        if (last) {
          out.add("");
        }
      } else if (s.equals("..")) {
        if (!out.isEmpty()) {
          out.remove(out.size() - 1);
        }
        if (last) {
          out.add("");
        }
      } else {
        out.add(s);
      }
    }
    return (absolute ? "/" : "") + String.join("/", out);
  }

  private static boolean isHttp(@Nullable String scheme) {
    return scheme != null && (scheme.equals("http") || scheme.equals("https"));
  }

  /** The five parts of a URI reference (RFC 3986 appendix B); the fragment is dropped. */
  private record Parts(
      @Nullable String scheme, @Nullable String authority, String path, @Nullable String query) {

    static @Nullable Parts parse(String s) {
      for (int i = 0; i < s.length(); i++) {
        char c = s.charAt(i);
        if (c <= ' ' || c == '"' || c == '<' || c == '>' || c == '\\' || c == '^' || c == '`'
            || c == '{' || c == '|' || c == '}' || c == 0x7F) {
          return null;
        }
      }
      String rest = s;
      int hash = rest.indexOf('#');
      if (hash >= 0) {
        rest = rest.substring(0, hash);
      }
      String scheme = null;
      int colon = rest.indexOf(':');
      if (colon > 0 && isScheme(rest.substring(0, colon))) {
        int firstDelimiter = firstOf(rest, "/?");
        if (firstDelimiter < 0 || colon < firstDelimiter) {
          scheme = rest.substring(0, colon).toLowerCase(Locale.ROOT);
          rest = rest.substring(colon + 1);
        }
      }
      String query = null;
      int question = rest.indexOf('?');
      if (question >= 0) {
        query = rest.substring(question + 1);
        rest = rest.substring(0, question);
      }
      String authority = null;
      if (rest.startsWith("//")) {
        int end = rest.indexOf('/', 2);
        authority = end < 0 ? rest.substring(2) : rest.substring(2, end);
        rest = end < 0 ? "" : rest.substring(end);
      }
      return new Parts(scheme, authority, rest, query);
    }

    private static int firstOf(String s, String chars) {
      for (int i = 0; i < s.length(); i++) {
        if (chars.indexOf(s.charAt(i)) >= 0) {
          return i;
        }
      }
      return -1;
    }

    private static boolean isScheme(String s) {
      if (s.isEmpty() || !isAsciiLetter(s.charAt(0))) {
        return false;
      }
      for (int i = 1; i < s.length(); i++) {
        char c = s.charAt(i);
        if (!isAsciiLetter(c) && !(c >= '0' && c <= '9') && c != '+' && c != '-' && c != '.') {
          return false;
        }
      }
      return true;
    }

    private static boolean isAsciiLetter(char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
  }
}
