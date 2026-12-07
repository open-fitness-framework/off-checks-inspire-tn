package org.openfitnessframework.off.checks.inspire.tn.schema;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.InspireTnChecksInfo;
import org.openfitnessframework.off.checks.inspire.tn.schema.internal.SchemaConformity;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.Digest;
import org.openfitnessframework.off.engine.spi.Check;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * XML Schema conformity against a pinned schema bundle (PROJ-5): whether every XML file of a
 * snapshot is valid against the XML Schema 1.0 set that starts from the parameter {@code
 * entrySchemas} and is read only from the ZIP archive named by the parameter {@code schema}.
 *
 * <p>The check implements the definition {@value #DEFINITION_ID}. It produces evidence only: a JSON
 * file with counts, one line per file and the grouped, masked validation errors. It never uses the
 * network, never reads {@code xsi:schemaLocation} and never starts a process. The compiled schema
 * set lives only inside one {@link #execute} call.
 *
 * @see <a
 *     href="https://github.com/open-fitness-framework/off-specification/blob/main/spec/0.3/open-fitness-framework-spec.md">OFF
 *     0.3 §7.1 AssertionDefinition</a>
 */
public final class XmlSchemaConformityCheck implements Check {

  /** The check id. */
  public static final String CHECK_ID =
      "https://open-fitness-framework.org/ofe/checks/xml-schema-conformity";

  /** The id of the definition this check implements. */
  public static final String DEFINITION_ID =
      "https://open-fitness-framework.org/defs/xml-schema-conformity/1.0";

  /** The resource path of the definition document in the plug-in JAR. */
  public static final String DEFINITION_PATH = "definitions/xml-schema-conformity-1.0.json";

  /** The SHA-256 of the definition document; the document never changes. */
  static final String DEFINITION_SHA_256 =
      "4e30507575ecd792d00328ce1dcb6c74427492389ac3b6f0365c257030bf5b99";

  /** The definition this check implements. */
  public static final ArtifactRef DEFINITION =
      new ArtifactRef(DEFINITION_ID, new Digest(Digest.SHA_256, DEFINITION_SHA_256));

  /** Creates the check; cheap and without side effects. */
  public XmlSchemaConformityCheck() {}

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
    ClassLoader loader = XmlSchemaConformityCheck.class.getClassLoader();
    return loader == null ? null : loader.getResourceAsStream(DEFINITION_PATH);
  }

  /**
   * Validates the snapshot and writes the evidence.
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
    return new SchemaConformity(DEFINITION_ID).run(context);
  }
}
