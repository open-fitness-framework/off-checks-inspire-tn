package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.gml.EndPoints;
import org.openfitnessframework.off.checks.inspire.tn.gml.GeometryProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlPosition;

/** PROJ-14: the node points of the first pass, found by object number. */
class NodeTableTest {

  private static final String SRS = "http://www.opengis.net/def/crs/EPSG/0/4258";

  private static EndPoints point(double a, double b) {
    GmlPosition p = new GmlPosition(a, b, a + " " + b, SRS);
    return new EndPoints(p, p, null);
  }

  @Test
  void findsNodesInAnyOrderAcrossPages() {
    NodeTable table = new NodeTable();
    // a nested node ends before the node around it, so numbers may come out of order
    for (int i = 0; i < 20_000; i++) {
      int object = i % 2 == 0 ? 3 * i + 3 : 3 * i - 3;
      table.put(object, point(i, -i));
    }
    table.put(1, EndPoints.of(GeometryProblem.BY_REFERENCE));
    table.seal();
    assertThat(table.isNode(1)).isTrue();
    assertThat(table.problem(1)).isEqualTo(GeometryProblem.BY_REFERENCE);
    assertThat(table.isNode(2)).isFalse();
    assertThat(table.isNode(-1)).isFalse();
    assertThat(table.isNode(3)).isTrue();
    assertThat(table.first(3 * 4 + 3)).isEqualTo(4.0);
    assertThat(table.second(3 * 4 + 3)).isEqualTo(-4.0);
    assertThat(table.problem(3 * 4 + 3)).isNull();
    GmlPosition p = table.position(3 * 19_999 - 3);
    assertThat(p.written()).isEqualTo("19999.0 -19999.0");
    assertThat(p.srsName()).isEqualTo(SRS);
    assertThatThrownBy(() -> table.first(2)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void ascendingNodesNeedNoSorting() {
    NodeTable table = new NodeTable();
    table.put(5, point(1, 2));
    table.put(9, EndPoints.of(GeometryProblem.MISSING));
    table.seal();
    assertThat(table.srsName(5)).isEqualTo(SRS);
    assertThat(table.problem(9)).isEqualTo(GeometryProblem.MISSING);
    assertThat(table.isNode(7)).isFalse();
  }
}
