package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openfitnessframework.off.checks.inspire.tn.plugin.BrokenSamples.Variant;
import org.openfitnessframework.off.checks.inspire.tn.plugin.ManifestConsistency.Finding;
import org.openfitnessframework.off.checks.inspire.tn.plugin.ManifestConsistency.Rule;

/**
 * The manifest consistency test on the sample plug-in and its broken variants (PROJ-3 AC-8 to
 * AC-14).
 */
class ManifestConsistencyTest {

  @TempDir Path dir;

  private List<Finding> check(SamplePlugin sample) {
    return ManifestConsistency.check(
        PluginJar.read(sample.build(dir)), SamplePlugin.pluginVersion());
  }

  @Test
  void theGoodSampleIsConsistent() {
    assertThat(check(SamplePlugin.standard())).isEmpty();
  }

  @Test
  void aJarWithoutServiceFileAndManifestHasNothingToCheck() {
    assertThat(check(SamplePlugin.standard().serviceFile(null).withoutManifest())).isEmpty();
  }

  static List<Variant> variants() {
    return BrokenSamples.all();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("variants")
  void aBrokenSampleBreaksExactlyItsRule(Variant variant) {
    List<Finding> findings = check(variant.model());

    assertThat(findings.stream().map(Finding::rule).collect(Collectors.toSet()))
        .as("rules broken by %s: %s", variant.name(), findings)
        .containsExactly(variant.rule());
    for (Finding finding : findings) {
      assertThat(finding.toString())
          .startsWith(variant.name() + ".jar: ")
          .contains(variant.rule().name());
    }
    assertThat(findings)
        .as("a finding names check %s and definition %s", variant.check(), variant.definition())
        .anySatisfy(f -> {
          assertThat(f.check()).isEqualTo(variant.check());
          assertThat(f.definition()).isEqualTo(variant.definition());
          if (variant.check() != null) {
            assertThat(f.toString()).contains("check " + variant.check());
          }
          if (variant.definition() != null) {
            assertThat(f.toString()).contains("definition " + variant.definition());
          }
        });
  }

  @Test
  void everyRuleHasABrokenSample() {
    Set<Rule> covered =
        BrokenSamples.all().stream()
            .map(Variant::rule)
            .filter(Objects::nonNull)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(Rule.class)));
    assertThat(covered).isEqualTo(EnumSet.allOf(Rule.class));
  }

  @Test
  void theDeclaredDefinitionsAreTheManifestsArtifactRefs() {
    PluginJar jar = PluginJar.read(SamplePlugin.standard().build(dir));
    assertThat(ManifestConsistency.declaredDefinitions(jar))
        .containsExactlyInAnyOrder(
            SamplePlugin.definition("contains-listed-words"),
            SamplePlugin.definition("contains-word"),
            SamplePlugin.definition("returns-null"),
            SamplePlugin.definition("slow"),
            SamplePlugin.definition("throws"));
    assertThat(ManifestConsistency.declaredChecks(jar))
        .containsExactly(SamplePlugin.SAMPLE_CHECK, SamplePlugin.MISBEHAVING_CHECK);
  }
}
