package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** AC-8: the accepted srsName forms and the built-in CRSs. */
class CrsTest {

  @Test
  void acceptsTheHttpAndUrnForms() {
    assertThat(Crs.code("http://www.opengis.net/def/crs/EPSG/0/4258")).isEqualTo(4258);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG::4258")).isEqualTo(4258);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG:6.6:4258")).isEqualTo(4258);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG:9.8.15:25832")).isEqualTo(25832);
  }

  @Test
  void rejectsEveryOtherForm() {
    assertThat(Crs.code("EPSG:4258")).isEqualTo(-1);
    assertThat(Crs.code("https://www.opengis.net/def/crs/EPSG/0/4258")).isEqualTo(-1);
    assertThat(Crs.code("http://www.opengis.net/def/crs/EPSG/0/04258")).isEqualTo(-1);
    assertThat(Crs.code("http://www.opengis.net/def/crs/EPSG/0/")).isEqualTo(-1);
    assertThat(Crs.code("http://www.opengis.net/def/crs/EPSG/0/42x8")).isEqualTo(-1);
    assertThat(Crs.code("http://www.opengis.net/def/crs/EPSG/0/1234567890")).isEqualTo(-1);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG:4258")).isEqualTo(-1);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG:6.:4258")).isEqualTo(-1);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG:.6:4258")).isEqualTo(-1);
    assertThat(Crs.code("urn:ogc:def:crs:EPSG:6a:4258")).isEqualTo(-1);
    assertThat(Crs.code("URN:OGC:DEF:CRS:EPSG::4258")).isEqualTo(-1);
    assertThat(Crs.code("http://www.opengis.net/def/crs/OGC/1.3/CRS84")).isEqualTo(-1);
  }

  @Test
  void knowsTheBuiltInCrss() {
    assertThat(Crs.ellipsoid(4258)).isEqualTo(Crs.Ellipsoid.GRS80);
    assertThat(Crs.ellipsoid(4937)).isEqualTo(Crs.Ellipsoid.GRS80);
    assertThat(Crs.ellipsoid(4326)).isEqualTo(Crs.Ellipsoid.WGS84);
    assertThat(Crs.ellipsoid(4979)).isEqualTo(Crs.Ellipsoid.WGS84);
    assertThat(Crs.ellipsoid(25832)).isNull();
    assertThat(Crs.PROJECTED).hasSize(2 + 14 + 11).allMatch(Crs::isBuiltInProjected);
    assertThat(Crs.isBuiltInProjected(3036)).isFalse();
    assertThat(Crs.isBuiltInProjected(25839)).isFalse();
    assertThat(Crs.isBuiltInProjected(31467)).isFalse();
    assertThat(Crs.uri(3035)).isEqualTo("http://www.opengis.net/def/crs/EPSG/0/3035");
  }
}
