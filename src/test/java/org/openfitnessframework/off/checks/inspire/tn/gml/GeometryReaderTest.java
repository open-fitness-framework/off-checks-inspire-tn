package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The number and dimension rules of the geometry reader (PROJ-8 AC-7, AC-8). */
class GeometryReaderTest {

  @Test
  void parsesOnlyFiniteXsDoubleLiterals() {
    assertThat(GeometryReader.parse("50")).isEqualTo(50);
    assertThat(GeometryReader.parse("-8.25")).isEqualTo(-8.25);
    assertThat(GeometryReader.parse("+.5")).isEqualTo(0.5);
    assertThat(GeometryReader.parse("1.")).isEqualTo(1);
    assertThat(GeometryReader.parse("1.5E3")).isEqualTo(1500);
    assertThat(GeometryReader.parse("2e-2")).isEqualTo(0.02);
    for (String bad :
        new String[] {
          "", "-", ".", "e5", "1e", "1e+", "INF", "-INF", "NaN", "1d", "1f", "0x1p3", "1,5",
          "1e400", "١"
        }) {
      assertThat(GeometryReader.parse(bad)).as(bad).isNaN();
    }
  }

  @Test
  void srsDimensionIsAnIntegerOfAtLeastTwo() {
    assertThat(GeometryReader.dimension("2")).isEqualTo(2);
    assertThat(GeometryReader.dimension(" 3 ")).isEqualTo(3);
    assertThat(GeometryReader.dimension("1")).isEqualTo(-1);
    assertThat(GeometryReader.dimension("0")).isEqualTo(-1);
    assertThat(GeometryReader.dimension("")).isEqualTo(-1);
    assertThat(GeometryReader.dimension("2.0")).isEqualTo(-1);
    assertThat(GeometryReader.dimension("1234567890")).isEqualTo(-1);
  }

  @Test
  void endPointsHaveEitherPositionsOrAProblem() {
    GmlPosition p = new GmlPosition(1, 2, "1 2", "x");
    assertThat(new EndPoints(p, p, null).problem()).isNull();
    assertThat(EndPoints.of(GeometryProblem.INVALID).first()).isNull();
    assertThatThrownBy(() -> new EndPoints(p, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new EndPoints(p, p, GeometryProblem.INVALID))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
