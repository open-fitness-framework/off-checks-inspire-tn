package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

/** AC-9 and AC-10: geodesic and planar distances. */
class DistancesTest {

  /**
   * Reference distances computed once, outside the build, with GeographicLib-Java 2.0 ({@code
   * net.sf.geographiclib.Geodesic.Inverse}, C. F. F. Karney, "Algorithms for geodesics", 2013) on
   * GRS80 ({@code new Geodesic(6378137, 1 / 298.257222101)}) and WGS 84 ({@code Geodesic.WGS84}).
   * The second points were found with {@code Geodesic.Direct} and rounded to 10 decimals; the
   * distances are those of the rounded points, in metres to nanometres. The build does not depend
   * on GeographicLib. Columns: ellipsoid, lat1, lon1, lat2, lon2, distance.
   */
  private static final String[][] REFERENCE = {
    {"GRS80", "38.7223", "-9.1393", "38.7223000090", "-9.1393000000", "0.000999092"},
    {"WGS84", "59.9139", "10.7522", "59.9139000172", "10.7522000105", "0.002004280"},
    {"GRS80", "37.9838", "23.7275", "37.9838000319", "23.7275000402", "0.005000960"},
    {"WGS84", "60.1699", "24.9384", "60.1699000000", "24.9384001801", "0.009998007"},
    {"GRS80", "64.1466", "-21.9426", "64.1465997557", "-21.9425991385", "0.050001514"},
    {"WGS84", "40.4168", "-3.7038", "40.4167990994", "-3.7038000000", "0.100005013"},
    {"GRS80", "52.5200", "13.4050", "52.5199970555", "13.4049966200", "0.399996909"},
    {"WGS84", "41.9028", "12.4964", "41.9028000000", "12.4963939742", "0.500001161"},
    {"GRS80", "52.2297", "21.0122", "52.2297026961", "21.0121923951", "0.599997021"},
    {"WGS84", "53.3498", "-6.2603", "53.3498089839", "-6.2603002621", "0.999996123"},
    {"GRS80", "69.6492", "18.9553", "69.6492112050", "18.9553557609", "2.500002613"},
    {"WGS84", "35.8989", "14.5146", "35.8988681360", "14.5146391625", "5.000005399"},
    {"GRS80", "44.4268", "26.1025", "44.4267363658", "26.1024111999", "10.000000448"},
    {"WGS84", "48.8566", "2.3522", "48.8567589616", "2.3519590987", "24.999998666"},
    {"GRS80", "48.2082", "16.3738", "48.2086428316", "16.3739168184", "50.000001516"},
    {"WGS84", "59.3293", "18.0686", "59.3291441116", "18.0703299844", "100.000001875"},
    {"GRS80", "50.8503", "4.3517", "50.8480868555", "4.3510835850", "249.999999082"},
    {"WGS84", "67.8558", "20.2253", "67.8565780382", "20.2135984594", "499.999999039"},
    {"GRS80", "42.6977", "23.3219", "42.7033621514", "23.3268855813", "749.999995837"},
    {"WGS84", "56.9496", "24.1052", "56.9516190281", "24.1212123853", "1000.000002326"},
    {"GRS80", "59.4370", "24.7536", "59.4339288245", "24.7370416819", "999.999998746"},
    {"WGS84", "47.0000", "6.0000", "47.0000000269", "6.0000000034", "0.003001655"},
  };

  @Test
  void geodesicDistancesAgreeWithGeographicLibToWithinOneMillimetre() {
    assertThat(REFERENCE.length).isGreaterThanOrEqualTo(20);
    double worst = 0;
    for (String[] r : REFERENCE) {
      Crs.Ellipsoid e = r[0].equals("GRS80") ? Crs.Ellipsoid.GRS80 : Crs.Ellipsoid.WGS84;
      double d =
          Distances.geodesic(
              Double.parseDouble(r[1]),
              Double.parseDouble(r[2]),
              Double.parseDouble(r[3]),
              Double.parseDouble(r[4]),
              e);
      double expected = Double.parseDouble(r[5]);
      assertThat(d).as("%s", List.of(r)).isCloseTo(expected, within(0.001));
      worst = Math.max(worst, Math.abs(d - expected));
    }
    // far better than the 1 mm the definition promises (about 2 micrometres)
    assertThat(worst).isLessThan(1e-5);
  }

  @Test
  void theDistanceIsSymmetricAndZeroForTheSamePoint() {
    assertThat(Distances.geodesic(50, 8, 50, 8, Crs.Ellipsoid.GRS80)).isZero();
    double ab = Distances.geodesic(50, 8, 50.1, 8.1, Crs.Ellipsoid.GRS80);
    double ba = Distances.geodesic(50.1, 8.1, 50, 8, Crs.Ellipsoid.GRS80);
    assertThat(ab).isCloseTo(ba, within(1e-9));
  }

  @Test
  void longitudesAcrossTheAntimeridianAreNormalized() {
    double across = Distances.geodesic(10, 179.9999, 10, -179.9999, Crs.Ellipsoid.WGS84);
    double inside = Distances.geodesic(10, 0, 10, 0.0002, Crs.Ellipsoid.WGS84);
    assertThat(across).isCloseTo(inside, within(1e-6));
  }

  @Test
  void nearlyAntipodalPointsFallBackToTheGreatCircle() {
    double d = Distances.geodesic(0, 0, 0.5, 179.7, Crs.Ellipsoid.WGS84);
    // the geodesic is about 19,936 km; the sphere is good to about 0.5 percent
    assertThat(d).isCloseTo(19_936_000, within(150_000.0));
    double meridian = Distances.geodesic(-89.9999, 0, 89.9999, 0, Crs.Ellipsoid.GRS80);
    assertThat(meridian).isCloseTo(20_003_931, within(100.0));
  }

  @Test
  void planarDistancesUseTheFirstTwoCoordinates() {
    assertThat(Distances.planar(500000, 5540000, 500000, 5540000.6)).isCloseTo(0.6, within(1e-9));
    assertThat(Distances.planar(0, 0, 3, 4)).isEqualTo(5);
  }
}
