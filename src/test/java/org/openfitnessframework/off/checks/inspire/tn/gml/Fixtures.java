package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Objects;

/** The committed GML fixtures under {@code src/test/resources/fixtures/gml}. */
final class Fixtures {

  private Fixtures() {}

  static Path dir(String name) {
    URL url =
        Objects.requireNonNull(
            Fixtures.class.getResource("/fixtures/gml/" + name), "fixture " + name);
    try {
      return Path.of(url.toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }
}
