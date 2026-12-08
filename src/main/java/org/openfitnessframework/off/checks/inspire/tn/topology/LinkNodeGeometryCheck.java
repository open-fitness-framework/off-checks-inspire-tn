package org.openfitnessframework.off.checks.inspire.tn.topology;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.InspireTnChecksInfo;
import org.openfitnessframework.off.checks.inspire.tn.topology.internal.LinkNodeGeometry;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.engine.spi.Check;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * Link–node geometry topology with a configurable tolerance (PROJ-8): whether every link of a
 * transport network (the parameter {@code linkTypes}) starts at the node of its {@code
 * net:startNode} and ends at the node of its {@code net:endNode} within {@code tolerance} metres.
 *
 * <p>The check implements the definition {@value #DEFINITION_ID}, a test. Node references resolve
 * exactly as in the reference resolution check; ends that cannot be judged (reference, geometry or
 * CRS problems) are counted as not assessable, never as failures. Distances are geodesic on the
 * GRS80 or WGS 84 ellipsoid for the built-in geographic CRSs and planar for projected CRSs, without
 * a geometry library, a CRS database or any transformation. It produces evidence only: a JSON file
 * with the parameters, counts, a distance histogram, one line per file and the grouped findings. It
 * never uses the network and never starts a process; node points live only inside one {@link
 * #execute} call.
 *
 * @see <a
 *     href="https://github.com/open-fitness-framework/off-specification/blob/main/spec/0.3/open-fitness-framework-spec.md">OFF
 *     0.3 §7.1 AssertionDefinition</a>
 */
public final class LinkNodeGeometryCheck implements Check {

  /** The check id. */
  public static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/inspire-tn/link-node-geometry";

  /** The id of the definition this check implements. */
  public static final String DEFINITION_ID =
      "https://open-fitness-framework.org/defs/inspire-tn/link-node-geometry/1.0";

  /** The resource path of the definition document in the plug-in JAR. */
  public static final String DEFINITION_PATH = "definitions/inspire-tn-link-node-geometry-1.0.json";

  /** The SHA-256 of the definition document; the document never changes. */
  static final String DEFINITION_SHA_256 =
      "14812a3e33367fc9a8f00243550a9d62440d99607efcb64ae2110f602ac652e8";

  /** The definition this check implements. */
  public static final ArtifactRef DEFINITION =
      new ArtifactRef(DEFINITION_ID, new Digest(Digest.SHA_256, DEFINITION_SHA_256));

  /** Creates the check; cheap and without side effects. */
  public LinkNodeGeometryCheck() {}

  @Override
  public String id() {
    return CHECK_ID;
  }

  @Override
  public String version() {
    return InspireTnChecksInfo.VERSION;
  }

  @Override
  public Set<ArtifactRef> definitions() {
    return Set.of(DEFINITION);
  }

  @Override
  public @Nullable InputStream openDefinition(ArtifactRef definition) throws IOException {
    if (!DEFINITION.equals(definition)) {
      return null;
    }
    ClassLoader loader = LinkNodeGeometryCheck.class.getClassLoader();
    return loader == null ? null : loader.getResourceAsStream(DEFINITION_PATH);
  }

  /**
   * Judges the link ends of the snapshot and writes the evidence.
   *
   * @param context the check context
   * @return the result
   * @throws InterruptedException if the deadline passed
   * @throws IOException if the evidence cannot be written
   * @throws IllegalArgumentException if the definition or the parameters are not this check's
   */
  @Override
  public CheckResult execute(CheckContext context) throws InterruptedException, IOException {
    if (!DEFINITION.equals(context.definitionRef())) {
      throw new IllegalArgumentException("not a definition of this check");
    }
    return new LinkNodeGeometry(DEFINITION_ID).run(context);
  }
}
