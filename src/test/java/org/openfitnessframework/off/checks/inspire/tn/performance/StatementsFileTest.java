package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.performance.StatementsFile.Named;
import org.openfitnessframework.off.checks.inspire.tn.plugin.PinnedDefinitions;

/** PROJ-10 AC-5: the recorded statements name the pinned definitions and artifacts. */
class StatementsFileTest {

  @TempDir Path dir;

  @Test
  void theRecordedStatementsAreTheFourOfTheSpec() throws Exception {
    StatementsFile file = StatementsFile.load(StatementsFile.SOURCE, Path.of("artifacts"));
    assertThat(file.statements())
        .extracting(Named::name)
        .containsExactlyElementsOf(StatementsFile.NAMES);
    for (Named n : file.statements()) {
      assertThat(PinnedDefinitions.MAIN).contains(n.statement().definition());
    }
    String text = Files.readString(StatementsFile.SOURCE, StandardCharsets.UTF_8);
    assertThat(text)
        .contains("RoadTransportNetwork.xsd", "wfs/2.0/wfs.xsd")
        .contains("\"formOfWay\"", "\"surfaceCategory\"", "\"direction\"", "\"restriction\"")
        .contains("\"startNode\"", "\"endNode\"", "\"element\"")
        .contains("\"value\": \"0.5\"", "http://qudt.org/vocab/unit/M");
  }

  @Test
  void anArtifactWithAnotherDigestIsRefused() throws Exception {
    Path artifacts = Files.createDirectories(dir.resolve("artifacts"));
    String json = Files.readString(Path.of("artifacts", "artifacts.json"), StandardCharsets.UTF_8);
    Files.writeString(
        artifacts.resolve("artifacts.json"),
        json.replace(
            "a30c047b8de3baaad29c2e644e15b6cc0becb720e0238d3af0bd2cd5d408e582", "0".repeat(64)),
        StandardCharsets.UTF_8);
    assertThatThrownBy(() -> StatementsFile.load(StatementsFile.SOURCE, artifacts))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("inspire-tn-ro-4.0-schemas");
  }
}
