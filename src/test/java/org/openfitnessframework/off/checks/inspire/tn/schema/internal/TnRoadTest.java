package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.model.Outcome;

/** AC-12, AC-24 (direct), EC-6: the vendored TN Road bundle on synthetic TN Road fixtures. */
class TnRoadTest {

  @TempDir Path tmp;

  private static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures", "schema");

  private Runs.Run run(String fixture, List<String> files, String... entrySchemas)
      throws Exception {
    byte[] bundle = Runs.tnBundle();
    return Runs.run(
        FIXTURES.resolve(fixture),
        files,
        bundle,
        Runs.parameters(bundle, entrySchemas),
        null,
        tmp.resolve("out-" + fixture + "-" + entrySchemas.length + entrySchemas[0].length()));
  }

  @Test
  void aValidFilePassesWithBothEntrySchemas() throws Exception {
    Runs.Run run = run("valid", List.of("road-network.gml"), Runs.TN_RO, Runs.WFS);
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.count("errors")).isZero();
    assertThat(run.count("warnings")).isZero();
  }

  @Test
  void theOrderOfTheEntrySchemasDoesNotMatterAndIsKeptInTheEvidence() throws Exception {
    Runs.Run run = run("valid", List.of("road-network.gml"), Runs.WFS, Runs.TN_RO);
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
    assertThat(((JsonArray) Runs.member(run.json(), "entrySchemas")).elements())
        .extracting(Runs::string)
        .containsExactly(Runs.WFS, Runs.TN_RO);
  }

  @Test
  void withoutTheWfsSchemaTheRootHasNoDeclaration() throws Exception {
    Runs.Run run = run("valid", List.of("road-network.gml"), Runs.TN_RO);
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints()).containsExactly("cvc-elt.1.a");
    assertThat(run.paths()).containsExactly("/wfs:FeatureCollection");
  }

  @Test
  void dataSplitOverSeveralFilesPasses() throws Exception {
    Runs.Run run = run("split", List.of("road-links.gml", "road-nodes.gml"), Runs.TN_RO, Runs.WFS);
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.count("valid")).isEqualTo(2);
  }

  @Test
  void aMissingRequiredPropertyIsOneGroupAnchoredAtTheFeature() throws Exception {
    Runs.Run run = run("one-error", List.of("road-network.gml"), Runs.TN_RO, Runs.WFS);
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints()).containsExactly("cvc-complex-type.2.4.a");
    assertThat(run.paths()).containsExactly("tn-ro:RoadLink[@gml:id='RoadLink_1']/net:endNode");
    assertThat(Runs.string(Runs.member(run.json(), "namespaces", "net")))
        .isEqualTo("http://inspire.ec.europa.eu/schemas/net/4.0");
  }

  @Test
  void aDoctypeMakesTheFileNotAssessable() throws Exception {
    Runs.Run run = run("doctype", List.of("road-network.gml"), Runs.TN_RO, Runs.WFS);
    assertThat(run.test().outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.result().limitations()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(run.constraints()).containsExactly("DTD_NOT_ALLOWED");
  }
}
