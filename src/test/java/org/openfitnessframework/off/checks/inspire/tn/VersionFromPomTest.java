package org.openfitnessframework.off.checks.inspire.tn;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * PROJ-12 AC-6: the plug-in's version is written only in {@code pom.xml}. The plug-in manifest and
 * {@link InspireTnChecksInfo} take it from the project version at build time, so the release
 * component's version changes (which touch only {@code pom.xml} and {@code CHANGELOG.md}) keep them
 * right.
 */
class VersionFromPomTest {

  private static final Path MANIFEST =
      Path.of("src", "main", "resources", "META-INF", "ofe", "plugin-manifest.json");
  private static final Path TEMPLATE =
      Path.of(
          "src/main/java-templates/org/openfitnessframework/off/checks/inspire/tn",
          "InspireTnChecksInfo.java");

  private static String read(Path path) throws IOException {
    return Files.readString(path, UTF_8);
  }

  @Test
  void theSourceManifestTakesEveryCheckVersionFromThePom() throws IOException {
    Matcher versions = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]*)\"").matcher(read(MANIFEST));
    int count = 0;
    while (versions.find()) {
      assertThat(versions.group(1)).isEqualTo("${project.version}");
      count++;
    }
    assertThat(count).isEqualTo(4);
  }

  @Test
  void theVersionConstantIsGeneratedFromThePom() throws IOException {
    assertThat(read(TEMPLATE)).contains("VERSION = \"${project.version}\";");
    assertThat(Path.of("src/main/java/org/openfitnessframework/off/checks/inspire/tn"))
        .isDirectoryNotContaining("glob:**/InspireTnChecksInfo.java");
  }

  @Test
  void theBuiltClassesAndManifestCarryTheProjectVersion() throws IOException {
    String version = System.getProperty("plugin.version");
    assertThat(version).isNotBlank();
    assertThat(InspireTnChecksInfo.VERSION).isEqualTo(version);
    String built = read(Path.of("target", "classes", "META-INF", "ofe", "plugin-manifest.json"));
    assertThat(built).doesNotContain("${").contains("\"version\": \"" + version + "\"");
  }
}
