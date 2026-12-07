package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The packaged plug-in JAR of this repository (PROJ-3 AC-1 to AC-4, AC-7, AC-15, AC-16): content,
 * JAR manifest, published POM, manifest consistency, definition pins and loading through the
 * engine. Runs after {@code package} against {@code target/off-checks-inspire-tn-<version>.jar}.
 */
class PluginJarIT {

  private static Path jarFile() {
    String configured = System.getProperty("plugin.jar");
    assertThat(configured).as("system property plugin.jar (set by the POM)").isNotBlank();
    return Path.of(configured);
  }

  private static PluginJar jar() {
    return PluginJar.read(jarFile());
  }

  @Test
  void theMainArtifactIsTheShadedPluginJar() {
    assertThat(jarFile().getFileName())
        .hasToString("off-checks-inspire-tn-" + SamplePlugin.pluginVersion() + ".jar");
    assertThat(jarFile().resolveSibling("original-" + jarFile().getFileName())).exists();
  }

  @Test
  void theJarHasOnlyAllowedEntriesAndItsManifestEntries() {
    assertThat(JarContentRules.mainJar().check(jar())).isEmpty();
  }

  @Test
  void thePublishedPomDeclaresTheEngineLibrariesAsProvidedAndBundlesNothing() throws Exception {
    // the shade plug-in writes a dependency-reduced POM only when it bundled something; otherwise
    // the project POM is published as it is
    Path reduced = Path.of(System.getProperty("plugin.dependencyReducedPom", "missing"));
    Path pom = Files.isRegularFile(reduced) ? reduced : Path.of("pom.xml");
    List<String[]> dependencies = dependencies(pom);

    assertThat(dependencies)
        .extracting(d -> d[0] + ":" + d[1] + ":" + d[2])
        .contains(
            "org.open-fitness-framework:off-core:provided",
            "org.open-fitness-framework:off-engine-spi:provided",
            "org.jspecify:jspecify:provided");
    assertThat(dependencies)
        .as("bundled libraries must not be dependencies of the published POM")
        .allSatisfy(d -> assertThat(d[2]).isIn("provided", "test"));
  }

  @Test
  void theJarIsConsistentAndItsDefinitionsArePinned() {
    assertThat(ManifestConsistency.check(jar(), SamplePlugin.pluginVersion())).isEmpty();
    assertThat(DefinitionPins.check(jar(), PinnedDefinitions.MAIN)).isEmpty();
  }

  @Test
  void theEngineLoadsTheJarWithoutProblems() {
    try (EngineHarness harness = EngineHarness.forPackagedJar()) {
      assertThat(harness.registry().checks())
          .extracting(c -> c.id())
          .containsExactlyInAnyOrderElementsOf(ManifestConsistency.declaredChecks(jar()));
    }
  }

  @Test
  void theMainClassesAreNotOnTheIntegrationTestClassPath() {
    // otherwise the engine would load the plug-in's checks from the class path, not from the JAR
    assertThatThrownBy(() ->
            Class.forName("org.openfitnessframework.off.checks.inspire.tn.InspireTnChecksInfo"))
        .isInstanceOf(ClassNotFoundException.class);
  }

  /** groupId, artifactId and scope (default compile) of the POM's direct dependencies. */
  private static List<String[]> dependencies(Path pom) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    factory.setNamespaceAware(true);
    Element project = factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
    List<String[]> result = new ArrayList<>();
    Element dependencies = child(project, "dependencies");
    if (dependencies == null) {
      return result;
    }
    NodeList nodes = dependencies.getChildNodes();
    for (int i = 0; i < nodes.getLength(); i++) {
      if (nodes.item(i) instanceof Element d && d.getLocalName().equals("dependency")) {
        result.add(
            new String[] {
              text(d, "groupId", ""), text(d, "artifactId", ""), text(d, "scope", "compile")
            });
      }
    }
    return result;
  }

  private static @org.jspecify.annotations.Nullable Element child(Element parent, String name) {
    for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && name.equals(e.getLocalName())) {
        return e;
      }
    }
    return null;
  }

  private static String text(Element parent, String name, String fallback) {
    Element e = child(parent, name);
    return e == null ? fallback : e.getTextContent().strip();
  }
}
