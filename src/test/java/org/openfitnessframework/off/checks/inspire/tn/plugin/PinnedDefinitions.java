package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.util.Set;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.Digest;

/**
 * The definition {@code ArtifactRef}s of this plug-in, pinned (PROJ-3 AC-15). A feature that adds a
 * definition adds its reference here, in the same pull request as the check and the manifest entry.
 * A definition document never changes once released: other bytes are a new definition version with
 * a new id.
 */
public final class PinnedDefinitions {

  private PinnedDefinitions() {}

  /** XML Schema conformity 1.0 (PROJ-5). */
  static final ArtifactRef XML_SCHEMA_CONFORMITY_1_0 =
      new ArtifactRef(
          "https://open-fitness-framework.org/defs/xml-schema-conformity/1.0",
          new Digest(
              "sha-256", "4e30507575ecd792d00328ce1dcb6c74427492389ac3b6f0365c257030bf5b99"));

  /** Codelist conformance 1.0 (PROJ-6). */
  static final ArtifactRef CODELIST_CONFORMANCE_1_0 =
      new ArtifactRef(
          "https://open-fitness-framework.org/defs/codelist-conformance/1.0",
          new Digest(
              "sha-256", "87323ba5948e4990ecf7abeacc7b22a4d974ca14c67aea88fa141ea72b092a77"));

  /** XML reference resolution 1.0 (PROJ-7). */
  static final ArtifactRef XML_REFERENCE_RESOLUTION_1_0 =
      new ArtifactRef(
          "https://open-fitness-framework.org/defs/xml-reference-resolution/1.0",
          new Digest(
              "sha-256", "5069fefab8e573bd165c22082a10eb56dc7a8ed8602395ffc163c7fd274d6f0a"));

  /** Link–node geometry 1.0 (PROJ-8). */
  static final ArtifactRef INSPIRE_TN_LINK_NODE_GEOMETRY_1_0 =
      new ArtifactRef(
          "https://open-fitness-framework.org/defs/inspire-tn/link-node-geometry/1.0",
          new Digest(
              "sha-256", "49988e6587fff96f5c3ddfead9f9212d45c30c935226f13a65074adfee4a7391"));

  /** The pinned definitions of the main JAR. */
  public static final Set<ArtifactRef> MAIN =
      Set.of(
          XML_SCHEMA_CONFORMITY_1_0,
          CODELIST_CONFORMANCE_1_0,
          XML_REFERENCE_RESOLUTION_1_0,
          INSPIRE_TN_LINK_NODE_GEOMETRY_1_0);
}
