package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** AC-7: the bundle is read in memory, hardened, and never extracted. */
class SchemaBundleTest {

  private static BundleProblem problemOf(byte[] zip) throws Exception {
    SchemaBundle.Read read = SchemaBundle.read(zip);
    assertThat(read.bundle()).isNull();
    return java.util.Objects.requireNonNull(read.problem());
  }

  @Test
  void aZipIsReadByEntryNameWithTheHostInLowerCaseAndDirectoriesSkipped() throws Exception {
    Map<String, String> entries = new LinkedHashMap<>();
    entries.put("Example.ORG/", "");
    entries.put("Example.ORG/a/b.xsd", "<b/>");
    entries.put("top.xsd", "<t/>");
    SchemaBundle bundle =
        java.util.Objects.requireNonNull(SchemaBundle.read(TestBundles.zip(entries)).bundle());
    assertThat(bundle).isNotNull();
    assertThat(bundle.get("example.org/a/b.xsd"))
        .isEqualTo("<b/>".getBytes(StandardCharsets.UTF_8));
    assertThat(bundle.get("top.xsd")).isNotNull();
    assertThat(bundle.size()).isEqualTo(2);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/example.org/a.xsd",
        "example.org/../a.xsd",
        "..",
        "example.org/a..b.xsd",
        "example.org\\a.xsd",
        "C:/a.xsd"
      })
  void anEntryNameThatIsAbsoluteOrContainsDotDotOrABackslashIsRefused(String name)
      throws Exception {
    BundleProblem p = problemOf(TestBundles.zip(Map.of(name, "<x/>")));
    assertThat(p.code()).isEqualTo(BundleProblem.Code.SCHEMA_BUNDLE_INVALID);
    assertThat(p.detail()).isEqualTo(BundleProblem.Detail.ENTRY_NAME_NOT_ALLOWED);
    assertThat(p.entry()).isEqualTo(name);
  }

  @Test
  void anEmptyEntryNameIsRefused() {
    assertThat(SchemaBundle.isAllowedName("")).isFalse();
    assertThat(SchemaBundle.isAllowedName("example.org/a.xsd")).isTrue();
  }

  @Test
  void anEntryThatAppearsTwiceIsRefused() throws Exception {
    // ZipOutputStream refuses duplicates, so the second entry differs only in the host's case
    Map<String, String> entries = new LinkedHashMap<>();
    entries.put("example.org/a.xsd", "<a/>");
    entries.put("EXAMPLE.org/a.xsd", "<a/>");
    BundleProblem p = problemOf(TestBundles.zip(entries));
    assertThat(p.detail()).isEqualTo(BundleProblem.Detail.DUPLICATE_ENTRY);
    assertThat(p.entry()).isEqualTo("EXAMPLE.org/a.xsd");
  }

  @Test
  void anEntryNameThatIsLiterallyRepeatedIsRefused() throws Exception {
    byte[] one = TestBundles.zip(Map.of("example.org/a.xsd", "<a/>"));
    byte[] twice = duplicateFirstEntry(one);
    assertThat(problemOf(twice).detail()).isEqualTo(BundleProblem.Detail.DUPLICATE_ENTRY);
  }

  @Test
  void moreThanTenThousandEntriesAreRefusedAndExactlyTenThousandAreRead() throws Exception {
    assertThat(SchemaBundle.read(manyEntries(10_000)).bundle()).isNotNull();
    BundleProblem p = problemOf(manyEntries(10_001));
    assertThat(p.detail()).isEqualTo(BundleProblem.Detail.TOO_MANY_ENTRIES);
  }

  @Test
  void entriesThatUncompressToMoreThan256MiBAreRefusedWhileReading() throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] zeros = new byte[1 << 20];
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry("example.org/a.xsd"));
      for (int i = 0; i < 200; i++) {
        zip.write(zeros);
      }
      zip.closeEntry();
      zip.putNextEntry(new ZipEntry("example.org/b.xsd"));
      for (int i = 0; i < 57; i++) {
        zip.write(zeros);
      }
      zip.closeEntry();
    }
    BundleProblem p = problemOf(out.toByteArray());
    assertThat(p.detail()).isEqualTo(BundleProblem.Detail.TOO_LARGE);
    assertThat(p.entry()).isEqualTo("example.org/b.xsd");
  }

  @Test
  void exactlyAtTheByteLimitIsRead() throws Exception {
    byte[] zip = TestBundles.zip(Map.of("a.xsd", "12345"));
    assertThat(SchemaBundle.read(zip, 10, 5).bundle()).isNotNull();
    assertThat(SchemaBundle.read(zip, 10, 4).problem()).isNotNull();
  }

  @Test
  void bytesThatAreNotAZipOrACorruptZipAreRefused() throws Exception {
    assertThat(problemOf("not a zip".getBytes(StandardCharsets.UTF_8)).detail())
        .isEqualTo(BundleProblem.Detail.NOT_A_ZIP);
    assertThat(problemOf(new byte[] {'P', 'K'}).detail()).isEqualTo(BundleProblem.Detail.NOT_A_ZIP);
    assertThat(problemOf(new byte[] {'P', 'K', 9, 9}).detail())
        .isEqualTo(BundleProblem.Detail.NOT_A_ZIP);
    assertThat(problemOf(new byte[] {'P', 'K', 3, 9}).detail())
        .isEqualTo(BundleProblem.Detail.NOT_A_ZIP);
    byte[] zip = TestBundles.zip(Map.of("example.org/a.xsd", "<a>some content here</a>"));
    byte[] corrupt = java.util.Arrays.copyOf(zip, 40);
    assertThat(problemOf(corrupt).detail()).isEqualTo(BundleProblem.Detail.NOT_A_ZIP);
  }

  @Test
  void anEmptyZipIsABundleWithoutSchemas() throws Exception {
    SchemaBundle bundle =
        java.util.Objects.requireNonNull(SchemaBundle.read(TestBundles.zip(Map.of())).bundle());
    assertThat(bundle).isNotNull();
    assertThat(bundle.size()).isZero();
  }

  @Test
  void anInterruptedThreadStopsReading() {
    byte[] zip = manyEntries(3);
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> SchemaBundle.read(zip)).isInstanceOf(InterruptedException.class);
    } finally {
      Thread.interrupted();
    }
  }

  private static byte[] manyEntries(int n) {
    Map<String, byte[]> entries = new LinkedHashMap<>();
    for (int i = 0; i < n; i++) {
      entries.put("example.org/" + i + ".xsd", new byte[0]);
    }
    return TestBundles.zipBytes(entries);
  }

  /** A ZIP whose local entry is repeated: the bytes before the central directory, twice. */
  private static byte[] duplicateFirstEntry(byte[] zip) {
    int central = -1;
    for (int i = 0; i + 3 < zip.length; i++) {
      if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 1 && zip[i + 3] == 2) {
        central = i;
        break;
      }
    }
    assertThat(central).isPositive();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(zip, 0, central);
    out.write(zip, 0, central);
    return out.toByteArray();
  }
}
