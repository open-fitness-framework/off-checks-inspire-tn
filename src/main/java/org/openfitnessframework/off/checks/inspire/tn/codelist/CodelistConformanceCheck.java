package org.openfitnessframework.off.checks.inspire.tn.codelist;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.InspireTnChecksInfo;
import org.openfitnessframework.off.checks.inspire.tn.codelist.internal.CodelistConformance;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.engine.spi.Check;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * Codelist conformance against pinned codelist snapshots (PROJ-6): the share of the coded values of
 * a snapshot (the {@code xlink:href} of the properties named by the parameter {@code bindings})
 * that are valid values of the Re3gistry JSON exports the bindings name.
 *
 * <p>The check implements the definition {@value #DEFINITION_ID}, a measurement from 0 to 1 with
 * the details {@code countedValues} and {@code validValues}. It produces evidence only: a JSON file
 * with the bindings, counts, one line per file and the grouped findings. It never uses the network,
 * never follows a codelist URI and never starts a process; the snapshots live only inside one
 * {@link #execute} call.
 *
 * @see <a
 *     href="https://github.com/open-fitness-framework/off-specification/blob/main/spec/0.3/open-fitness-framework-spec.md">OFF
 *     0.3 §7.1 AssertionDefinition</a>
 */
public final class CodelistConformanceCheck implements Check {

  /** The check id. */
  public static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/codelist-conformance";

  /** The id of the definition this check implements. */
  public static final String DEFINITION_ID =
      "https://open-fitness-framework.org/defs/codelist-conformance/1.0";

  /** The resource path of the definition document in the plug-in JAR. */
  public static final String DEFINITION_PATH = "definitions/codelist-conformance-1.0.json";

  /** The SHA-256 of the definition document; the document never changes. */
  static final String DEFINITION_SHA_256 =
      "87323ba5948e4990ecf7abeacc7b22a4d974ca14c67aea88fa141ea72b092a77";

  /** The definition this check implements. */
  public static final ArtifactRef DEFINITION =
      new ArtifactRef(DEFINITION_ID, new Digest(Digest.SHA_256, DEFINITION_SHA_256));

  /** Creates the check; cheap and without side effects. */
  public CodelistConformanceCheck() {}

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
    ClassLoader loader = CodelistConformanceCheck.class.getClassLoader();
    return loader == null ? null : loader.getResourceAsStream(DEFINITION_PATH);
  }

  /**
   * Measures the snapshot and writes the evidence.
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
    return new CodelistConformance(DEFINITION_ID).run(context);
  }
}
