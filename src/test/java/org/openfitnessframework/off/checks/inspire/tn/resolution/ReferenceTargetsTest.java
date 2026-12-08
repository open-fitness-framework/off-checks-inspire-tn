package org.openfitnessframework.off.checks.inspire.tn.resolution;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** AC-17 and EC-7: which targets stay unmasked in evidence. */
class ReferenceTargetsTest {

  @Test
  void fragmentReferencesWithAnNcNameStay() {
    for (String v :
        new String[] {
          "#RoadNode_1", "nodes.gml#RoadNode_1", "../a/b-c_d.gml#x.y", "#\u00e9t\u00e9"
        }) {
      assertThat(ReferenceTargets.evidence(v)).as(v).isEqualTo(v);
    }
  }

  @Test
  void plainAbsoluteUrisStayWithOrWithoutAnNcNameFragment() {
    for (String v :
        new String[] {
          "https://data.example.org/tn/RoadNode_1",
          "http://data.example.org/tn/a.gml#RoadNode_1",
          "urn:x-example:node:1",
          "HTTPS://data.example.org:8443/x%20y"
        }) {
      assertThat(ReferenceTargets.evidence(v)).as(v).isEqualTo(v);
    }
  }

  @Test
  void surroundingWhitespaceIsKeptAsWritten() {
    assertThat(ReferenceTargets.evidence("  #RoadNode_1\n")).isEqualTo("  #RoadNode_1\n");
  }

  @Test
  void everythingElseIsMasked() {
    for (String v :
        new String[] {
          "",
          "   ",
          "#",
          "#1abc",
          "#a b",
          "a b.gml#x",
          "nodes.gml",
          "nodes?.gml#x",
          "https://data.example.org/tn?secret=planted",
          "https://user:planted@data.example.org/tn",
          "https://data.example.org/" + "p".repeat(275),
          "#" + "p".repeat(300),
          "https://data.example.org/tn/a b",
          "https://data.example.org/tn#1x",
          "ftp://data.example.org/x",
          "mailto:planted@example.org",
          "https://data.example.org/a#b#c"
        }) {
      assertThat(ReferenceTargets.evidence(v)).as(v).isEqualTo(ReferenceTargets.MASK);
    }
  }
}
