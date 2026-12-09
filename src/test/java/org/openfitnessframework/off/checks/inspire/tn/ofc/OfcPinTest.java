package org.openfitnessframework.off.checks.inspire.tn.ofc;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * PROJ-13 AC-13: the OFC version is pinned in one place, {@code ofc.version} in {@code pom.xml};
 * the copy of {@code openapi.yaml} the stand-in is checked against (AC-12) and the image the
 * real-OFC test starts (AC-11) are of that version.
 */
class OfcPinTest {

  private static final Path COMPOSE = OpenApiContract.DIR.resolve("compose.yml");
  private static final Pattern IMAGE =
      Pattern.compile("^\\s*image:\\s*ghcr\\.io/open-fitness-framework/off-catalogue.*$");
  private static final Pattern PINNED_IMAGE =
      Pattern.compile(
          "^\\s*image:\\s*ghcr\\.io/open-fitness-framework/off-catalogue:"
              + "\\$\\{OFC_VERSION:\\?[^}]*}\\s*$");

  @Test
  void theCopyOfOpenApiIsOfThePinnedVersion() throws IOException {
    String version = OpenApiContract.pinnedVersion();
    JsonNode record =
        JsonMapper.builder()
            .build()
            .readTree(Files.readString(OpenApiContract.DIR.resolve("openapi.source.json"), UTF_8));

    assertThat(record.path("version").asString()).isEqualTo(version);
    assertThat(record.path("source").asString())
        .startsWith(
            "https://github.com/open-fitness-framework/off-catalogue/blob/v" + version + "/");
    Path copy = OpenApiContract.DIR.resolve("openapi-" + version + ".yaml");
    assertThat(copy).isRegularFile();
    assertThat(OfcStandIn.sha256(Files.readAllBytes(copy)))
        .as("the copy is byte for byte the file of off-catalogue v" + version)
        .isEqualTo(record.path("sha256").asString());
    try (Stream<Path> files = Files.list(OpenApiContract.DIR)) {
      assertThat(files.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("openapi-")))
          .as("exactly one copy of openapi.yaml")
          .containsExactly(copy.getFileName().toString());
    }
    assertThat(OpenApiContract.pinned().operation("POST", "/v1/definitions")).isNotNull();
  }

  @Test
  void theImageOfTheRealOfcTestIsThePinnedVersion() throws IOException {
    List<String> images =
        Files.readAllLines(COMPOSE, UTF_8).stream()
            .filter(l -> IMAGE.matcher(l).matches())
            .toList();

    assertThat(images).as("ofc migrate and ofc serve").hasSize(2);
    assertThat(images)
        .as("the tag comes from OFC_VERSION, which OfcPublishIT sets to ofc.version")
        .allMatch(l -> PINNED_IMAGE.matcher(l).matches());
    assertThat(
            Files.readString(
                Path.of(
                    "src",
                    "test",
                    "java",
                    "org",
                    "openfitnessframework",
                    "off",
                    "checks",
                    "inspire",
                    "tn",
                    "ofc",
                    "OfcPublishIT.java"),
                UTF_8))
        .containsPattern("\"OFC_VERSION\",\\s*OpenApiContract\\.pinnedVersion\\(\\)");
  }

  @Test
  void theDockerJobRunsTheRealOfcTest() throws IOException {
    String ci = Files.readString(Path.of(".github", "workflows", "ci.yml"), UTF_8);

    assertThat(ci).containsPattern("-Dit\\.test=[^\\n]*OfcPublishIT");
  }
}
