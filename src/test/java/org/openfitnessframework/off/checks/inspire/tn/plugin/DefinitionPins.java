package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * The definition pin test (PROJ-3 AC-15): the definition {@code ArtifactRef}s of a plug-in JAR's
 * manifest must equal a list committed in the test sources, so that a definition never changes
 * silently under the same id.
 */
public final class DefinitionPins {

  private DefinitionPins() {}

  /**
   * Compares the manifest's definitions with the pinned list.
   *
   * @param jar the JAR
   * @param pinned the committed list
   * @return one message per added, removed or changed definition, naming the JAR and the
   *     definition; empty if they are equal
   */
  public static List<String> check(PluginJar jar, Set<ArtifactRef> pinned) {
    Set<ArtifactRef> declared = ManifestConsistency.declaredDefinitions(jar);
    Map<String, Set<String>> declaredById = byId(declared);
    Map<String, Set<String>> pinnedById = byId(pinned);
    Set<String> ids = new TreeSet<>(declaredById.keySet());
    ids.addAll(pinnedById.keySet());
    List<String> problems = new ArrayList<>();
    for (String id : ids) {
      Set<String> now = declaredById.getOrDefault(id, Set.of());
      Set<String> then = pinnedById.getOrDefault(id, Set.of());
      if (now.equals(then)) {
        continue;
      }
      String what;
      if (then.isEmpty()) {
        what = "is in the manifest (sha-256 " + now + ") but not in the pinned list";
      } else if (now.isEmpty()) {
        what = "is pinned (sha-256 " + then + ") but no longer in the manifest";
      } else {
        what = "changed: pinned sha-256 " + then + ", manifest sha-256 " + now;
      }
      problems.add(
          jar.name()
              + ": definition "
              + id
              + " "
              + what
              + "; a changed document is a new definition version, update the pinned list"
              + " only together with code and manifest");
    }
    return problems;
  }

  private static Map<String, Set<String>> byId(Set<ArtifactRef> refs) {
    return refs.stream()
        .sorted(Comparator.comparing(ArtifactRef::id))
        .collect(
            Collectors.groupingBy(
                ArtifactRef::id,
                TreeMap::new,
                Collectors.mapping(
                    r -> r.digest().value(), Collectors.toCollection(TreeSet::new))));
  }
}
