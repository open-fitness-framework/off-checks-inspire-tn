package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

/**
 * Horizontal distances in metres, in pure Java with {@link StrictMath} so that every platform gives
 * the same bits (AC-9, AC-10, AC-16).
 */
final class Distances {

  /** Convergence of the longitude difference on the auxiliary sphere, in radians. */
  private static final double CONVERGENCE = 1e-12;

  /** The most iterations before Vincenty's formula is taken not to converge. */
  private static final int ITERATIONS = 200;

  private Distances() {}

  /**
   * The planar Euclidean distance of the first two coordinates.
   *
   * @param x1 first coordinate of the first point
   * @param y1 second coordinate of the first point
   * @param x2 first coordinate of the second point
   * @param y2 second coordinate of the second point
   * @return the distance
   */
  static double planar(double x1, double y1, double x2, double y2) {
    return StrictMath.hypot(x2 - x1, y2 - y1);
  }

  /**
   * The geodesic distance on an ellipsoid by Vincenty's inverse formula (Vincenty 1975), iterated
   * until the longitude difference on the auxiliary sphere changes by less than 10⁻¹² rad. For
   * nearly antipodal points, where the iteration does not converge, the great-circle distance on a
   * sphere of radius (2a + b) / 3 is returned (good to about 0.5 %).
   *
   * @param lat1 latitude of the first point, degrees
   * @param lon1 longitude of the first point, degrees
   * @param lat2 latitude of the second point, degrees
   * @param lon2 longitude of the second point, degrees
   * @param ellipsoid the ellipsoid
   * @return the distance in metres
   */
  static double geodesic(
      double lat1, double lon1, double lat2, double lon2, Crs.Ellipsoid ellipsoid) {
    double a = ellipsoid.a;
    double f = ellipsoid.f;
    double b = a * (1 - f);
    double l = StrictMath.toRadians(normalize(lon2 - lon1));
    double phi1 = StrictMath.toRadians(lat1);
    double phi2 = StrictMath.toRadians(lat2);
    double u1 = StrictMath.atan2((1 - f) * StrictMath.sin(phi1), StrictMath.cos(phi1));
    double u2 = StrictMath.atan2((1 - f) * StrictMath.sin(phi2), StrictMath.cos(phi2));
    double sinU1 = StrictMath.sin(u1);
    double cosU1 = StrictMath.cos(u1);
    double sinU2 = StrictMath.sin(u2);
    double cosU2 = StrictMath.cos(u2);

    double lambda = l;
    double sinSigma;
    double cosSigma;
    double sigma;
    double cos2Alpha;
    double cos2SigmaM;
    for (int i = 0; ; i++) {
      double sinLambda = StrictMath.sin(lambda);
      double cosLambda = StrictMath.cos(lambda);
      double p = cosU2 * sinLambda;
      double q = cosU1 * sinU2 - sinU1 * cosU2 * cosLambda;
      sinSigma = StrictMath.sqrt(p * p + q * q);
      if (sinSigma == 0) {
        return 0;
      }
      cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda;
      sigma = StrictMath.atan2(sinSigma, cosSigma);
      double sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma;
      cos2Alpha = 1 - sinAlpha * sinAlpha;
      cos2SigmaM = cos2Alpha != 0 ? cosSigma - 2 * sinU1 * sinU2 / cos2Alpha : 0;
      double c = f / 16 * cos2Alpha * (4 + f * (4 - 3 * cos2Alpha));
      double previous = lambda;
      lambda =
          l
              + (1 - c)
                  * f
                  * sinAlpha
                  * (sigma
                      + c
                          * sinSigma
                          * (cos2SigmaM + c * cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)));
      if (StrictMath.abs(lambda - previous) < CONVERGENCE) {
        break;
      }
      if (i >= ITERATIONS || StrictMath.abs(lambda) > StrictMath.PI) {
        return greatCircle(phi1, phi2, l, (2 * a + b) / 3);
      }
    }
    double uSquared = cos2Alpha * (a * a - b * b) / (b * b);
    double bigA =
        1 + uSquared / 16384 * (4096 + uSquared * (-768 + uSquared * (320 - 175 * uSquared)));
    double bigB = uSquared / 1024 * (256 + uSquared * (-128 + uSquared * (74 - 47 * uSquared)));
    double deltaSigma =
        bigB
            * sinSigma
            * (cos2SigmaM
                + bigB
                    / 4
                    * (cosSigma * (-1 + 2 * cos2SigmaM * cos2SigmaM)
                        - bigB
                            / 6
                            * cos2SigmaM
                            * (-3 + 4 * sinSigma * sinSigma)
                            * (-3 + 4 * cos2SigmaM * cos2SigmaM)));
    return b * bigA * (sigma - deltaSigma);
  }

  /** A longitude difference in [-180, 180]. */
  private static double normalize(double degrees) {
    double d = StrictMath.IEEEremainder(degrees, 360);
    return d;
  }

  private static double greatCircle(double phi1, double phi2, double l, double radius) {
    double h =
        StrictMath.pow(StrictMath.sin((phi2 - phi1) / 2), 2)
            + StrictMath.cos(phi1)
                * StrictMath.cos(phi2)
                * StrictMath.pow(StrictMath.sin(l / 2), 2);
    return 2 * radius * StrictMath.asin(StrictMath.min(1, StrictMath.sqrt(h)));
  }
}
