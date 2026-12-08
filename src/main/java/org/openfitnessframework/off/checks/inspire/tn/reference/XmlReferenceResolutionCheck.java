package org.openfitnessframework.off.checks.inspire.tn.reference;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.InspireTnChecksInfo;
import org.openfitnessframework.off.checks.inspire.tn.reference.internal.ReferenceResolution;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.engine.spi.Check;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * Reference resolution across the files of a snapshot (PROJ-7): whether every {@code xlink:href} of
 * the properties named by the parameter {@code properties} that points into the snapshot resolves
 * to exactly one object of an allowed type, also across files.
 *
 * <p>The check implements the definition {@value #DEFINITION_ID}, a test. References outside the
 * snapshot are counted, never followed and never a failure; a target that could lie in a file not
 * read completely is not assessable, never a failure. It produces evidence only: a JSON file with
 * the parameters, counts per property, one line per file and the grouped findings. It never uses
 * the network and never starts a process; the object index lives only inside one {@link #execute}
 * call.
 *
 * @see <a
 *     href="https://github.com/open-fitness-framework/off-specification/blob/main/spec/0.3/open-fitness-framework-spec.md">OFF
 *     0.3 §7.1 AssertionDefinition</a>
 */
public final class XmlReferenceResolutionCheck implements Check {

  /** The check id. */
  public static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/xml-reference-resolution";

  /** The id of the definition this check implements. */
  public static final String DEFINITION_ID =
      "https://open-fitness-framework.org/defs/xml-reference-resolution/1.0";

  /** The resource path of the definition document in the plug-in JAR. */
  public static final String DEFINITION_PATH = "definitions/xml-reference-resolution-1.0.json";

  /** The SHA-256 of the definition document; the document never changes. */
  static final String DEFINITION_SHA_256 =
      "0c9a5f11d5a2149f0cf70f0aae8a4a779d5a5fbbbf494ae404d64d47479e1d70";

  /** The definition this check implements. */
  public static final ArtifactRef DEFINITION =
      new ArtifactRef(DEFINITION_ID, new Digest(Digest.SHA_256, DEFINITION_SHA_256));

  /** Creates the check; cheap and without side effects. */
  public XmlReferenceResolutionCheck() {}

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
    ClassLoader loader = XmlReferenceResolutionCheck.class.getClassLoader();
    return loader == null ? null : loader.getResourceAsStream(DEFINITION_PATH);
  }

  /**
   * Resolves the references of the snapshot and writes the evidence.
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
    return new ReferenceResolution(DEFINITION_ID).run(context);
  }
}
