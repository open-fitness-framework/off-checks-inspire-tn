package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;

/** AC-21, AC-22, AC-23, AC-25, AC-26: the vendored bundle, its file list, index and NOTICE. */
class BundleArtifactsTest {

  private static final Path ARTIFACTS = Path.of("artifacts");
  private static final String NAME = "inspire-tn-ro-4.0-schemas-2026-12-07";
  private static final String DIGEST =
      "a30c047b8de3baaad29c2e644e15b6cc0becb720e0238d3af0bd2cd5d408e582";

  private static JsonObject json(Path file) throws IOException {
    return Runs.json(Files.readString(file, StandardCharsets.UTF_8));
  }

  private static List<JsonObject> objects(JsonValue array) {
    return ((JsonArray) array).elements().stream().map(v -> (JsonObject) v).toList();
  }

  /** The entries in ZIP order, with their bytes. */
  private static Map<ZipEntry, byte[]> entries() throws IOException {
    Map<ZipEntry, byte[]> entries = new LinkedHashMap<>();
    try (ZipFile zip = new ZipFile(ARTIFACTS.resolve(NAME + ".zip").toFile())) {
      for (ZipEntry e : zip.stream().toList()) {
        try (var in = zip.getInputStream(e)) {
          entries.put(e, in.readAllBytes());
        }
      }
    }
    return entries;
  }

  @Test
  void theIndexListsTheBundleWithItsDigest() throws Exception {
    JsonObject index = json(ARTIFACTS.resolve("artifacts.json"));
    List<JsonObject> artifacts = objects(Runs.member(index, "artifacts"));
    List<JsonObject> bundles =
        artifacts.stream()
            .filter(o -> Runs.string(Runs.member(o, "path")).equals(NAME + ".zip"))
            .toList();
    assertThat(bundles).hasSize(1);
    JsonObject a = bundles.get(0);
    assertThat(a.members().keySet()).containsExactly("id", "digest", "path");
    assertThat(Runs.string(Runs.member(a, "id")))
        .isEqualTo(
            "https://open-fitness-framework.org/artifacts/inspire-tn-ro-4.0-schemas/2026-12-07");
    assertThat(Runs.string(Runs.member(a, "path"))).isEqualTo(NAME + ".zip");
    assertThat(Runs.string(Runs.member(a, "digest", "algorithm"))).isEqualTo("sha-256");
    assertThat(Runs.string(Runs.member(a, "digest", "value"))).isEqualTo(DIGEST);
    assertThat(Digests.sha256(Files.readAllBytes(ARTIFACTS.resolve(NAME + ".zip"))).value())
        .isEqualTo(DIGEST);
  }

  @Test
  void everyEntryIsInTheFileListWithItsUrlDateAndDigest() throws Exception {
    JsonObject list = json(ARTIFACTS.resolve(NAME + ".files.json"));
    assertThat(Runs.string(Runs.member(list, "bundle"))).isEqualTo(NAME + ".zip");
    assertThat(((JsonArray) Runs.member(list, "entrySchemas")).elements())
        .extracting(Runs::string)
        .containsExactly(Runs.TN_RO, Runs.WFS);
    Map<String, JsonObject> files = new LinkedHashMap<>();
    for (JsonObject f : objects(Runs.member(list, "files"))) {
      files.put(Runs.string(Runs.member(f, "entry")), f);
    }
    Map<ZipEntry, byte[]> entries = entries();
    assertThat(entries.keySet())
        .extracting(ZipEntry::getName)
        .containsExactlyInAnyOrderElementsOf(files.keySet());
    for (Map.Entry<ZipEntry, byte[]> e : entries.entrySet()) {
      JsonObject f = Objects.requireNonNull(files.get(e.getKey().getName()));
      String url = Runs.string(Runs.member(f, "url"));
      assertThat(BundleUrls.key(url)).isEqualTo(e.getKey().getName());
      assertThat(Runs.string(Runs.member(f, "retrieved"))).isEqualTo("2026-12-07");
      assertThat(Runs.string(Runs.member(f, "sha256")))
          .as(url)
          .isEqualTo(Digests.sha256(e.getValue()).value());
    }
    // the entry schemas and the GML schema are part of the closure
    assertThat(files)
        .containsKeys(
            BundleUrls.key(Runs.TN_RO),
            BundleUrls.key(Runs.WFS),
            "schemas.opengis.net/gml/3.2.1/gml.xsd",
            "www.w3.org/1999/xlink.xsd");
  }

  @Test
  void theZipIsSortedStoredWithFixedTimesAndRebuildsToTheSameBytes() throws Exception {
    Map<ZipEntry, byte[]> entries = entries();
    List<String> names = new ArrayList<>();
    for (ZipEntry e : entries.keySet()) {
      names.add(e.getName());
      assertThat(e.getMethod()).as(e.getName()).isEqualTo(ZipEntry.STORED);
      assertThat(e.getTimeLocal()).isEqualTo(LocalDateTime.of(1980, 1, 1, 0, 0, 2));
      assertThat(e.getExtra())
          .as("no extended timestamp, which would depend on the time zone")
          .isNull();
    }
    assertThat(names).isSorted();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
      for (Map.Entry<ZipEntry, byte[]> e : entries.entrySet()) {
        byte[] bytes = e.getValue();
        ZipEntry entry = new ZipEntry(e.getKey().getName());
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(bytes.length);
        entry.setCompressedSize(bytes.length);
        CRC32 crc = new CRC32();
        crc.update(bytes);
        entry.setCrc(crc.getValue());
        entry.setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0, 2));
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
      }
    }
    assertThat(Digests.sha256(out.toByteArray()).value()).isEqualTo(DIGEST);
  }

  @Test
  void theNoticeNamesEveryGroupWithSourceTermsAndDate() throws Exception {
    String notice = Files.readString(Path.of("NOTICE"), StandardCharsets.UTF_8);
    assertThat(notice)
        .contains("INSPIRE schemas")
        .contains("CC BY 4.0")
        .contains("2011/833/EU")
        .contains("OGC Software License")
        .contains("GML 3.2.1", "WFS 2.0", "FES 2.0", "OWS 1.1.0")
        .contains("ISO 19139")
        .contains("Copyright ISO, all rights reserved")
        .contains("in the context of its implementation")
        .contains("as a schema location for others")
        .doesNotContain("NOT YET CONFIRMED")
        .contains("xlink.xsd")
        .contains("W3C Document License")
        .contains("GML 3.2.2 corrigendum")
        .contains("Retrieved: 2026-12-07");
  }

  @Test
  void theBuildScriptIsNeverRunByTheBuildOrCi() throws Exception {
    assertThat(Files.isRegularFile(Path.of("scripts", "build-schema-bundle"))).isTrue();
    assertThat(Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8))
        .doesNotContain("build-schema-bundle");
    Path github = Path.of(".github");
    if (Files.isDirectory(github)) {
      try (Stream<Path> files = Files.walk(github)) {
        for (Path f : files.filter(Files::isRegularFile).toList()) {
          assertThat(Files.readString(f, StandardCharsets.UTF_8))
              .as(f.toString())
              .doesNotContain("build-schema-bundle");
        }
      }
    }
  }
}
