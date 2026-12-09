package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;

/** AC-20 to AC-23: the vendored TN codelist snapshots, their file list, index and NOTICE. */
class CodelistArtifactsTest {

  private static final Path ARTIFACTS = Path.of("artifacts");
  private static final String DATE = "2026-12-08";
  private static final Path LIST = ARTIFACTS.resolve("inspire-codelists-" + DATE + ".files.json");

  private static JsonObject read(Path file) throws Exception {
    return Measure.json(Files.readString(file, StandardCharsets.UTF_8));
  }

  private static List<JsonObject> objects(JsonValue array) {
    List<JsonObject> list = new ArrayList<>();
    for (JsonValue v : ((JsonArray) array).elements()) {
      list.add((JsonObject) v);
    }
    return list;
  }

  private static String s(JsonObject o, String name) {
    return Measure.string(Measure.member(o, name));
  }

  @Test
  void theFileListNamesEveryTnCodelistWithUrlDateAndDigestOfItsFile() throws Exception {
    List<JsonObject> files = objects(Measure.member(read(LIST), "files"));
    assertThat(files)
        .extracting(f -> s(f, "name"))
        .containsExactlyElementsOf(CodelistTest.TN_CODELISTS);
    for (JsonObject f : files) {
      String name = s(f, "name");
      assertThat(s(f, "url"))
          .isEqualTo("http://inspire.ec.europa.eu/codelist/" + name + "/" + name + ".en.json");
      assertThat(s(f, "retrieved")).isEqualTo(DATE);
      assertThat(s(f, "path")).isEqualTo("inspire-codelist-" + name + "-" + DATE + ".en.json");
      byte[] bytes = Files.readAllBytes(ARTIFACTS.resolve(s(f, "path")));
      assertThat(Digests.sha256(bytes).value()).as(name).isEqualTo(s(f, "sha256"));
    }
  }

  @Test
  void everySnapshotFileIsListed() throws Exception {
    List<String> listed =
        objects(Measure.member(read(LIST), "files")).stream().map(f -> s(f, "path")).toList();
    try (Stream<Path> files = Files.list(ARTIFACTS)) {
      assertThat(
              files
                  .map(p -> Objects.requireNonNull(p.getFileName()).toString())
                  .filter(n -> n.startsWith("inspire-codelist-"))
                  .sorted()
                  .toList())
          .containsExactlyInAnyOrderElementsOf(listed);
    }
  }

  @Test
  void theIndexHasEverySnapshotWithItsDatedIdDigestAndPath() throws Exception {
    List<JsonObject> index =
        objects(Measure.member(read(ARTIFACTS.resolve("artifacts.json")), "artifacts"));
    for (JsonObject f : objects(Measure.member(read(LIST), "files"))) {
      String id =
          "https://open-fitness-framework.org/artifacts/inspire-codelists/"
              + s(f, "name")
              + "/"
              + DATE;
      assertThat(index)
          .filteredOn(a -> s(a, "id").equals(id))
          .singleElement()
          .satisfies(a -> {
            assertThat(s(a, "path")).isEqualTo(s(f, "path"));
            assertThat(Measure.string(Measure.member(a, "digest", "value")))
                .isEqualTo(s(f, "sha256"));
            assertThat(Measure.string(Measure.member(a, "digest", "algorithm")))
                .isEqualTo("sha-256");
          });
    }
  }

  @Test
  void noticeNamesTheRegistryCodelistsWithTheirTerms() throws Exception {
    String notice = Files.readString(Path.of("NOTICE"), StandardCharsets.UTF_8);
    int start = notice.indexOf("INSPIRE registry codelists");
    assertThat(start).isNotNegative();
    String section = notice.substring(start);
    assertThat(section)
        .contains("http://inspire.ec.europa.eu/codelist")
        .contains("Retrieved: " + DATE)
        .contains("CC BY 4.0")
        .contains("Attribution: © European Union, http://inspire.ec.europa.eu/codelist")
        .doesNotContain("NOT YET CONFIRMED")
        .contains("inspire-codelists-" + DATE + ".files.json");
  }

  @Test
  void theFetchScriptIsManualAndNeverPartOfTheBuild() throws Exception {
    Path script = Path.of("scripts", "fetch-codelists");
    assertThat(Files.isExecutable(script)).isTrue();
    assertThat(Files.readString(script, StandardCharsets.UTF_8))
        .contains("Run by hand only, never by `verify` or CI");
    assertThat(Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8))
        .doesNotContain("fetch-codelists");
  }
}
