package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.jar.Attributes;

/**
 * The content rules of a plug-in JAR (PROJ-3 AC-2 to AC-4): an allow-list checked entry by entry.
 * Allowed are classes under the base package (own classes and relocated libraries under its {@code
 * .shaded} subpackage), files under {@code definitions/}, the plug-in manifest, the {@code Check}
 * service file, {@code META-INF/LICENSE}, {@code META-INF/NOTICE}, {@code META-INF/MANIFEST.MF},
 * the plug-in's own Maven metadata and the directory entries of these. Everything else, e.g.
 * classes of provided dependencies, unrelocated library classes, {@code module-info.class}, {@code
 * META-INF/versions/}, other service files and signature files, is refused.
 *
 * @param basePackage the plug-in's base package, e.g. {@code
 *     org.openfitnessframework.off.checks.inspire.tn}
 * @param groupId the plug-in's Maven group id
 * @param artifactId the plug-in's Maven artifact id
 * @param moduleName the expected {@code Automatic-Module-Name}
 * @param version the plug-in version, the expected {@code Implementation-Version}
 */
public record JarContentRules(
    String basePackage, String groupId, String artifactId, String moduleName, String version) {

  /** Checks the components. */
  public JarContentRules {
    Objects.requireNonNull(basePackage, "basePackage");
    Objects.requireNonNull(groupId, "groupId");
    Objects.requireNonNull(artifactId, "artifactId");
    Objects.requireNonNull(moduleName, "moduleName");
    Objects.requireNonNull(version, "version");
  }

  /** The rules for this repository's plug-in JAR. */
  public static JarContentRules mainJar() {
    return new JarContentRules(
        "org.openfitnessframework.off.checks.inspire.tn",
        "org.open-fitness-framework",
        "off-checks-inspire-tn",
        "org.openfitnessframework.off.checks.inspire.tn",
        SamplePlugin.pluginVersion());
  }

  /** The rules for the sample plug-in of the tests. */
  public static JarContentRules sample() {
    return new JarContentRules(
        SamplePlugin.BASE_PACKAGE,
        SamplePlugin.GROUP_ID,
        SamplePlugin.ARTIFACT_ID,
        SamplePlugin.MODULE_NAME,
        SamplePlugin.pluginVersion());
  }

  /**
   * Checks every entry and the JAR manifest.
   *
   * @param jar the JAR
   * @return one message per problem, each naming the JAR; empty if the JAR is fine
   */
  public List<String> check(PluginJar jar) {
    List<String> problems = new ArrayList<>();
    for (String name : jar.names()) {
      String reason = refusal(name);
      if (reason != null) {
        problems.add(jar.name() + ": entry " + name + " is not allowed (" + reason + ")");
      }
    }
    Attributes main = jar.mainAttributes();
    if (!moduleName.equals(main.getValue("Automatic-Module-Name"))) {
      problems.add(
          jar.name()
              + ": META-INF/MANIFEST.MF must have Automatic-Module-Name: "
              + moduleName
              + " (found "
              + main.getValue("Automatic-Module-Name")
              + ")");
    }
    if (!version.equals(main.getValue("Implementation-Version"))) {
      problems.add(
          jar.name()
              + ": META-INF/MANIFEST.MF must have Implementation-Version: "
              + version
              + " (found "
              + main.getValue("Implementation-Version")
              + ")");
    }
    return problems;
  }

  /** Why an entry is refused, or {@code null} if it is allowed. */
  private @org.jspecify.annotations.Nullable String refusal(String name) {
    String base = basePackage.replace('.', '/') + "/";
    String maven = "META-INF/maven/" + groupId + "/" + artifactId + "/";
    if (name.endsWith("/")) {
      boolean allowed =
          base.startsWith(name)
              || name.startsWith(base)
              || name.startsWith("definitions/")
              || maven.startsWith(name)
              || name.startsWith(maven)
              || Set.of("META-INF/ofe/", "META-INF/services/").contains(name);
      return allowed ? null : "a directory outside the allowed places";
    }
    if (name.startsWith(base)) {
      return name.endsWith(".class") ? null : "only classes may be under the base package";
    }
    if (name.startsWith("definitions/") || name.startsWith(maven)) {
      return null;
    }
    if (Set.of(
            "META-INF/MANIFEST.MF",
            "META-INF/LICENSE",
            "META-INF/NOTICE",
            ManifestConsistency.MANIFEST_ENTRY,
            ManifestConsistency.SERVICE_ENTRY)
        .contains(name)) {
      return null;
    }
    if (name.endsWith("module-info.class")) {
      return "module-info.class: the plug-in is not a JPMS module";
    }
    if (name.startsWith("META-INF/versions/")) {
      return "multi-release entry";
    }
    if (name.startsWith("META-INF/services/")) {
      return "only the Check service file is allowed";
    }
    if (name.matches("META-INF/[^/]*\\.(SF|RSA|DSA|EC)")) {
      return "signature file";
    }
    if (name.endsWith(".class")) {
      return "a class outside the base package "
          + basePackage
          + " (provided dependency or"
          + " unrelocated library)";
    }
    return "not an own class, an own resource or a relocated library";
  }
}
