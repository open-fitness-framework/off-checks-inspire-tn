package org.example.ofe.sample;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.definition.DefinitionPlugin;
import org.openfitnessframework.off.core.definition.ReportContext;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionDefinition;
import org.openfitnessframework.off.core.model.AssertionRecord;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.core.Violation;
import org.openfitnessframework.off.engine.spi.Check;

/**
 * Base of the sample checks: id, version and definitions come from the {@code Catalog} class that
 * the test builder generates for each sample JAR, so that a broken variant can change exactly one
 * of them.
 */
abstract class CatalogCheck implements Check {

  private String[] check() {
    for (String[] row : Catalog.CHECKS) {
      if (row[0].equals(getClass().getName())) {
        return row;
      }
    }
    throw new IllegalStateException("not in the catalog: " + getClass().getName());
  }

  private String @Nullable [] definition(ArtifactRef ref) {
    for (String[] row : Catalog.DEFINITIONS) {
      if (row[0].equals(getClass().getName())
          && row[1].equals(ref.id())
          && row[2].equals(ref.digest().value())) {
        return row;
      }
    }
    return null;
  }

  @Override
  public String id() {
    return check()[1];
  }

  @Override
  public String version() {
    return check()[2];
  }

  @Override
  public Set<ArtifactRef> definitions() {
    Set<ArtifactRef> refs = new LinkedHashSet<>();
    for (String[] row : Catalog.DEFINITIONS) {
      if (row[0].equals(getClass().getName())) {
        refs.add(ref(row));
      }
    }
    return Set.copyOf(refs);
  }

  private static ArtifactRef ref(String[] row) {
    return new ArtifactRef(row[1], new Digest("sha-256", row[2]));
  }

  @Override
  public @Nullable InputStream openDefinition(ArtifactRef definition) throws IOException {
    String[] row = definition(definition);
    return row == null ? null : getClass().getClassLoader().getResourceAsStream(row[3]);
  }

  @Override
  public Optional<DefinitionPlugin> definitionPlugin(ArtifactRef definition) {
    String[] row = definition(definition);
    if (row == null || !Boolean.parseBoolean(row[4])) {
      return Optional.empty();
    }
    ArtifactRef ref = ref(row);
    return Optional.of(
        new DefinitionPlugin() {
          @Override
          public ArtifactRef definition() {
            return ref;
          }

          @Override
          public List<Violation> checkRecord(
              AssertionRecord record, AssertionDefinition definition, ReportContext context) {
            return List.of();
          }
        });
  }

  /**
   * Whether a definition reference is the one with the given id in the catalog.
   *
   * @param ref the reference
   * @param id the definition id
   * @return {@code true} if the ids are equal
   */
  static boolean is(ArtifactRef ref, String id) {
    return ref.id().equals(id);
  }
}
