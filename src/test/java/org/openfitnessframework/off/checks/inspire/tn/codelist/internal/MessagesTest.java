package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** AC-17, AC-18: which values stay unmasked. */
class MessagesTest {

  @Test
  void plainAbsoluteHttpHttpsAndUrnUrisStay() {
    assertThat(Messages.isPlainAbsoluteUri("http://inspire.ec.europa.eu/codelist/X/y")).isTrue();
    assertThat(Messages.isPlainAbsoluteUri("https://example.org")).isTrue();
    assertThat(Messages.isPlainAbsoluteUri("HTTPS://example.org:8080/a%20b")).isTrue();
    assertThat(Messages.isPlainAbsoluteUri("http://[::1]/x")).isTrue();
    assertThat(Messages.isPlainAbsoluteUri("urn:x-inspire:codelist:a")).isTrue();
    assertThat(Messages.isPlainAbsoluteUri("urn:ogc:def:crs:EPSG::4258")).isTrue();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/" + "a".repeat(243))).isTrue();
  }

  @Test
  void everythingElseIsMasked() {
    assertThat(Messages.isPlainAbsoluteUri("")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("singleCarriageway")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/" + "a".repeat(244))).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/a?x=1")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/a#f")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://user:pw@e.org/a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/a b")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/a\tb")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/a%2")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/a%zz")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/ä")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://e.org/<x>")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http:/e.org/a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http:///a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("http://:80/a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("ftp://e.org/a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("mailto:a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn:")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn:x")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn:x:")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn::a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn:-x:a")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn:a_b:c")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("urn:" + "a".repeat(33) + ":c")).isFalse();
    assertThat(Messages.isPlainAbsoluteUri("#local")).isFalse();
    assertThat(Messages.code("other")).isEqualTo("{value}");
  }

  @Test
  void standardNilReasonsAndUrisStayOthersAreMasked() {
    for (String r : new String[] {"inapplicable", "missing", "template", "unknown", "withheld"}) {
      assertThat(Messages.nilReason(r)).isEqualTo(r);
    }
    assertThat(Messages.nilReason("http://e.org/r")).isEqualTo("http://e.org/r");
    assertThat(Messages.nilReason("other:explanation")).isEqualTo("{value}");
    assertThat(Messages.nilReason(" unknown")).isEqualTo("{value}");
    assertThat(Messages.nilReason("Unknown")).isEqualTo("{value}");
  }
}
