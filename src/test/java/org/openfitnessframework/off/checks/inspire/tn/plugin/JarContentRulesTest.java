package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The content rules of a plug-in JAR on the sample plug-in and broken variants (PROJ-3 AC-2 to
 * AC-4, EC-7).
 */
class JarContentRulesTest {

  @TempDir Path dir;

  private List<String> check(SamplePlugin sample) {
    return JarContentRules.sample().check(PluginJar.read(sample.build(dir)));
  }

  @Test
  void theGoodSampleHasOnlyAllowedEntries() {
    assertThat(check(SamplePlugin.standard())).isEmpty();
  }

  @Test
  void theNoticeIsAllowed() {
    assertThat(check(SamplePlugin.standard().resource("META-INF/NOTICE", bytes("notice"))))
        .isEmpty();
  }

  static Stream<Arguments> refusedEntries() {
    return Stream.of(
        added("off-core class", "org/openfitnessframework/off/core/model/ArtifactRef.class"),
        added("off-engine-spi class", "org/openfitnessframework/off/engine/spi/Check.class"),
        added("Jackson class", "tools/jackson/core/JsonParser.class"),
        added("JSpecify class", "org/jspecify/annotations/Nullable.class"),
        added("module-info", "module-info.class"),
        added(
            "multi-release entry", "META-INF/versions/21/org/example/ofe/sample/SampleCheck.class"),
        added("foreign service file", "META-INF/services/java.sql.Driver"),
        added("signature SF", "META-INF/SAMPLE.SF"),
        added("signature RSA", "META-INF/SAMPLE.RSA"),
        added("signature DSA", "META-INF/SAMPLE.DSA"),
        added("signature EC", "META-INF/SAMPLE.EC"),
        added("foreign Maven metadata", "META-INF/maven/org.example/textlib/pom.properties"),
        added("resource under the base package", "org/example/ofe/sample/sample.properties"),
        added("resource at the root", "README.txt"),
        Arguments.of(
            "unrelocated library",
            (Consumer<SamplePlugin>) SamplePlugin::withoutRelocation,
            "org/example/textlib/Words.class"));
  }

  private static Arguments added(String what, String entry) {
    return Arguments.of(what, (Consumer<SamplePlugin>) s -> s.resource(entry, bytes(entry)), entry);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("refusedEntries")
  void anEntryOutsideTheAllowListIsRefused(
      String what, Consumer<SamplePlugin> change, String entry) {
    SamplePlugin sample = SamplePlugin.standard().fileName("broken.jar").with(change);

    assertThat(check(sample))
        .as(what)
        .isNotEmpty()
        .allSatisfy(p -> assertThat(p).startsWith("broken.jar: "))
        .anySatisfy(p -> assertThat(p).contains("entry " + entry + " is not allowed"));
  }

  @Test
  void theJarManifestNamesTheModuleAndTheVersion() {
    assertThat(check(SamplePlugin.standard().mainAttribute("Automatic-Module-Name", "sample")))
        .singleElement()
        .asString()
        .contains("Automatic-Module-Name: " + SamplePlugin.MODULE_NAME);
    assertThat(check(SamplePlugin.standard().mainAttribute("Implementation-Version", null)))
        .singleElement()
        .asString()
        .contains("Implementation-Version: " + SamplePlugin.pluginVersion());
  }

  /** Real bytes where the entry is a class on the test class path, else a marker text. */
  private static byte[] bytes(String entry) {
    try (InputStream in = JarContentRulesTest.class.getClassLoader().getResourceAsStream(entry)) {
      return in == null
          ? entry.getBytes(StandardCharsets.UTF_8)
          : Objects.requireNonNull(in).readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
