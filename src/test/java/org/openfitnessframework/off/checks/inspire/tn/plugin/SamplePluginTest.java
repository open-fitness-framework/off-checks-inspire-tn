package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The sample plug-in JAR built at test time (PROJ-3 AC-5, AC-6). */
class SamplePluginTest {

  @TempDir Path dir;

  @Test
  void theLibraryIsOnlyUnderTheShadedSubpackage() {
    PluginJar jar = PluginJar.read(SamplePlugin.standard().build(dir));
    String shaded = SamplePlugin.SHADED_LIBRARY_PACKAGE.replace('.', '/') + "/";
    String original = SamplePlugin.LIBRARY_PACKAGE.replace('.', '/') + "/";

    assertThat(jar.names()).contains(shaded + "Words.class");
    assertThat(jar.names()).noneMatch(n -> n.startsWith(original));
    // the sample check refers to the library only under its relocated name
    String sampleCheck =
        new String(
            jar.bytes(SamplePlugin.SAMPLE_CLASS.replace('.', '/') + ".class"),
            StandardCharsets.ISO_8859_1);
    assertThat(sampleCheck).contains(shaded + "Words");
    assertThat(sampleCheck.replace(shaded, "")).doesNotContain(original);
  }

  @Test
  void theSampleJarIsReproducible() throws Exception {
    Path first = SamplePlugin.standard().build(dir.resolve("a"));
    Path second = SamplePlugin.standard().build(dir.resolve("b"));
    assertThat(Files.readAllBytes(first)).isEqualTo(Files.readAllBytes(second));
  }

  @Test
  void theSampleJarIsNamedAfterThePluginVersion() {
    assertThat(SamplePlugin.standard().build(dir).getFileName())
        .hasToString(SamplePlugin.ARTIFACT_ID + "-" + SamplePlugin.pluginVersion() + ".jar");
  }
}
