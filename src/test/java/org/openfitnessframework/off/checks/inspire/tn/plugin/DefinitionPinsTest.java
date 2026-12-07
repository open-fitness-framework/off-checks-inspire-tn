package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.core.model.ArtifactRef;

/** The definition pin test on the sample plug-in (PROJ-3 AC-15). */
class DefinitionPinsTest {

  @TempDir Path dir;

  private static final ArtifactRef WORD = SamplePlugin.definition("contains-word");

  private static Set<ArtifactRef> samplePins() {
    Set<ArtifactRef> pins = new HashSet<>();
    for (String name :
        new String[] {"contains-listed-words", "contains-word", "returns-null", "slow", "throws"}) {
      pins.add(SamplePlugin.definition(name));
    }
    return pins;
  }

  private PluginJar sample() {
    return PluginJar.read(SamplePlugin.standard().build(dir));
  }

  @Test
  void matchingPinsPass() {
    assertThat(DefinitionPins.check(sample(), samplePins())).isEmpty();
  }

  @Test
  void aDefinitionThatIsNotPinnedFails() {
    Set<ArtifactRef> pins = samplePins();
    pins.remove(WORD);
    assertThat(DefinitionPins.check(sample(), pins))
        .singleElement()
        .asString()
        .contains(SamplePlugin.ARTIFACT_ID)
        .contains("definition " + WORD.id() + " is in the manifest");
  }

  @Test
  void aPinnedDefinitionThatIsGoneFails() {
    Set<ArtifactRef> pins = samplePins();
    ArtifactRef gone = new ArtifactRef("https://example.org/defs/sample/gone/1.0", WORD.digest());
    pins.add(gone);
    assertThat(DefinitionPins.check(sample(), pins))
        .singleElement()
        .asString()
        .contains("definition " + gone.id() + " is pinned");
  }

  @Test
  void aChangedDigestFails() {
    PluginJar changed =
        PluginJar.read(
            SamplePlugin.standard()
                .replaceDocument(
                    "contains-word",
                    (new String(
                                SamplePlugin.definitionBytes("contains-word"),
                                StandardCharsets.UTF_8)
                            + "\n")
                        .getBytes(StandardCharsets.UTF_8))
                .build(dir));
    assertThat(DefinitionPins.check(changed, samplePins()))
        .singleElement()
        .asString()
        .contains("definition " + WORD.id() + " changed")
        .contains(WORD.digest().value());
  }

  @Test
  void aJarWithoutManifestHasNoDefinitions() {
    PluginJar empty =
        PluginJar.read(SamplePlugin.standard().serviceFile(null).withoutManifest().build(dir));
    assertThat(DefinitionPins.check(empty, Set.of())).isEmpty();
    assertThat(DefinitionPins.check(empty, Set.of(WORD))).hasSize(1);
  }
}
