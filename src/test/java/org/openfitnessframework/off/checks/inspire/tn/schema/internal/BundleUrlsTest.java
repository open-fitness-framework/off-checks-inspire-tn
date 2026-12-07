package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** AC-4: bundle keys of URLs and the resolution of relative locations (RFC 3986). */
class BundleUrlsTest {

  @Test
  void httpAndHttpsLeadToTheSameKeyWithoutSchemeAndWithTheHostInLowerCase() {
    assertThat(BundleUrls.key("http://schemas.opengis.net/gml/3.2.1/gml.xsd"))
        .isEqualTo("schemas.opengis.net/gml/3.2.1/gml.xsd");
    assertThat(BundleUrls.key("https://Schemas.OpenGIS.net/gml/3.2.1/gml.xsd"))
        .isEqualTo("schemas.opengis.net/gml/3.2.1/gml.xsd");
    assertThat(BundleUrls.key("HTTPS://example.org/a/./b/../c.xsd#frag"))
        .isEqualTo("example.org/a/c.xsd");
  }

  @Test
  void otherSchemesQueriesAndRelativeUrlsHaveNoKey() {
    assertThat(BundleUrls.key("file:///etc/passwd")).isNull();
    assertThat(BundleUrls.key("ftp://example.org/a.xsd")).isNull();
    assertThat(BundleUrls.key("https://example.org/a.xsd?x=1")).isNull();
    assertThat(BundleUrls.key("a.xsd")).isNull();
    assertThat(BundleUrls.key("https:///a.xsd")).isNull();
    assertThat(BundleUrls.key("https://exa mple.org/a.xsd")).isNull();
    assertThat(BundleUrls.key("urn:x:y")).isNull();
  }

  @ParameterizedTest
  @CsvSource({
    // base, reference, expected
    "https://h/a/b/c.xsd, d.xsd, https://h/a/b/d.xsd",
    "https://h/a/b/c.xsd, ../d.xsd, https://h/a/d.xsd",
    "https://h/a/b/c.xsd, ../../../../d.xsd, https://h/d.xsd",
    "https://h/a/b/c.xsd, ./x/./y.xsd, https://h/a/b/x/y.xsd",
    "https://h/a/b/c.xsd, /root.xsd, https://h/root.xsd",
    "https://h/a/b/c.xsd, //other/x.xsd, https://other/x.xsd",
    "https://h/a/b/c.xsd, http://o/p.xsd, http://o/p.xsd",
    "https://h/a/b/c.xsd, ?q, https://h/a/b/c.xsd?q",
    "https://h/a/b/c.xsd?old, '', https://h/a/b/c.xsd?old",
    "https://h/a/b/c.xsd, #frag, https://h/a/b/c.xsd",
    "https://h, d.xsd, https://h/d.xsd",
    "https://h/a/b/c.xsd, x/.., https://h/a/b/",
    "https://h/a/b/c.xsd, x/., https://h/a/b/x/",
    "urn:a:b, d.xsd, urn:d.xsd",
    "https://h/a/b/c.xsd, d.xsd?q=1, https://h/a/b/d.xsd?q=1",
    "https://h/a/, ., https://h/a/"
  })
  void relativeLocationsResolveAgainstTheContainingSchema(
      String base, String reference, String expected) {
    assertThat(BundleUrls.resolve(base, reference)).isEqualTo(expected);
  }

  @Test
  void aRelativeLocationWithoutBaseOrAnInvalidReferenceDoesNotResolve() {
    assertThat(BundleUrls.resolve(null, "d.xsd")).isNull();
    assertThat(BundleUrls.resolve("relative/base.xsd", "d.xsd")).isNull();
    assertThat(BundleUrls.resolve("https://h/a.xsd", "with space.xsd")).isNull();
    assertThat(BundleUrls.resolve("https://h/a.xsd", "a{b}.xsd")).isNull();
    assertThat(BundleUrls.resolve(null, "https://h/abs.xsd")).isEqualTo("https://h/abs.xsd");
  }

  @Test
  void aColonAfterTheFirstSlashIsNoScheme() {
    assertThat(BundleUrls.resolve("https://h/a/b.xsd", "x/y:z.xsd"))
        .isEqualTo("https://h/a/x/y:z.xsd");
    assertThat(BundleUrls.resolve("https://h/a/b.xsd", "1a:b")).isEqualTo("https://h/a/1a:b");
    assertThat(BundleUrls.resolve("https://h/a/b.xsd", "a+b-c.d:x")).isEqualTo("a+b-c.d:x");
    assertThat(BundleUrls.resolve("https://h/a/b.xsd", "a_b:x")).isEqualTo("https://h/a/a_b:x");
  }

  @Test
  void theCanonicalUrlOfAKeyIsHttps() {
    assertThat(BundleUrls.canonical("example.org/a.xsd")).isEqualTo("https://example.org/a.xsd");
  }

  @Test
  void dotSegmentsAreRemoved() {
    assertThat(BundleUrls.removeDotSegments("/a/b/c/./../../g")).isEqualTo("/a/g");
    assertThat(BundleUrls.removeDotSegments("mid/content=5/../6")).isEqualTo("mid/6");
    assertThat(BundleUrls.removeDotSegments("/plain/path")).isEqualTo("/plain/path");
  }
}
