package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The CRS rules of PROJ-8 (AC-8 to AC-10): the accepted {@code srsName} forms, the built-in
 * geographic CRSs with their ellipsoids and the built-in projected CRSs. No CRS database: a CRS is
 * known by its EPSG code only, two forms of the same code are the same CRS, and no other
 * equivalence is assumed.
 */
final class Crs {

  /** The {@code http} form's prefix. */
  static final String HTTP = "http://www.opengis.net/def/crs/EPSG/0/";

  /** The {@code urn} forms' prefix; a version (possibly empty) and {@code :} follow. */
  static final String URN = "urn:ogc:def:crs:EPSG:";

  /** An ellipsoid by its semi-major axis and flattening. */
  enum Ellipsoid {
    /** GRS 1980, the ellipsoid of ETRS89. */
    GRS80(6378137.0, 1 / 298.257222101),
    /** WGS 84. */
    WGS84(6378137.0, 1 / 298.257223563);

    final double a;
    final double f;

    Ellipsoid(double a, double f) {
      this.a = a;
      this.f = f;
    }

    /** The name in the evidence. */
    String json() {
      return this == GRS80 ? "GRS80" : "WGS 84";
    }
  }

  /** The built-in geographic CRSs, in the evidence's order. */
  static final List<Integer> GEOGRAPHIC = List.of(4258, 4937, 4326, 4979);

  /** The built-in projected CRSs, in ascending order. */
  static final List<Integer> PROJECTED;

  static {
    List<Integer> codes = new ArrayList<>();
    codes.add(3034);
    codes.add(3035);
    for (int c = 3038; c <= 3051; c++) {
      codes.add(c);
    }
    for (int c = 25828; c <= 25838; c++) {
      codes.add(c);
    }
    PROJECTED = List.copyOf(codes);
  }

  private Crs() {}

  /**
   * The EPSG code of an {@code srsName} in one of the accepted forms: {@code
   * http://www.opengis.net/def/crs/EPSG/0/<code>}, {@code urn:ogc:def:crs:EPSG::<code>} or {@code
   * urn:ogc:def:crs:EPSG:<version>:<code>}, compared exactly. The code is a positive integer
   * without leading zeros (at most nine digits), the version digits separated by dots.
   *
   * @param srsName the value without surrounding XML whitespace
   * @return the code, or -1 for any other form
   */
  static int code(String srsName) {
    if (srsName.startsWith(HTTP)) {
      return number(srsName.substring(HTTP.length()));
    }
    if (srsName.startsWith(URN)) {
      String rest = srsName.substring(URN.length());
      int colon = rest.lastIndexOf(':');
      if (colon < 0 || !isVersion(rest.substring(0, colon))) {
        return -1;
      }
      return number(rest.substring(colon + 1));
    }
    return -1;
  }

  private static boolean isVersion(String version) {
    if (version.isEmpty()) {
      return true;
    }
    boolean digit = false;
    for (int i = 0; i < version.length(); i++) {
      char c = version.charAt(i);
      if (c >= '0' && c <= '9') {
        digit = true;
      } else if (c == '.' && digit) {
        digit = false;
      } else {
        return false;
      }
    }
    return digit;
  }

  private static int number(String s) {
    if (s.isEmpty() || s.length() > 9 || s.charAt(0) == '0') {
      return -1;
    }
    int n = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c < '0' || c > '9') {
        return -1;
      }
      n = n * 10 + (c - '0');
    }
    return n;
  }

  /**
   * The ellipsoid of a built-in geographic CRS.
   *
   * @param code the EPSG code
   * @return the ellipsoid, or {@code null} if the code is not a built-in geographic CRS
   */
  static @Nullable Ellipsoid ellipsoid(int code) {
    return switch (code) {
      case 4258, 4937 -> Ellipsoid.GRS80;
      case 4326, 4979 -> Ellipsoid.WGS84;
      default -> null;
    };
  }

  /**
   * Whether a code is a built-in projected CRS.
   *
   * @param code the EPSG code
   * @return {@code true} if built in
   */
  static boolean isBuiltInProjected(int code) {
    return code == 3034
        || code == 3035
        || (code >= 3038 && code <= 3051)
        || (code >= 25828 && code <= 25838);
  }

  /**
   * The {@code http} URI of a code.
   *
   * @param code the EPSG code
   * @return the URI
   */
  static String uri(int code) {
    return HTTP + code;
  }
}
