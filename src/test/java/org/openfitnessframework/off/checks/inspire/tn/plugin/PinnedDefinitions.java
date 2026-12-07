package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.util.Set;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * The definition {@code ArtifactRef}s of this plug-in, pinned (PROJ-3 AC-15). A feature that adds a
 * definition adds its reference here, in the same pull request as the check and the manifest entry.
 * A definition document never changes once released: other bytes are a new definition version with
 * a new id.
 */
final class PinnedDefinitions {

  private PinnedDefinitions() {}

  /** The pinned definitions of the main JAR; empty until the first check (PROJ-5). */
  static final Set<ArtifactRef> MAIN = Set.of();
}
