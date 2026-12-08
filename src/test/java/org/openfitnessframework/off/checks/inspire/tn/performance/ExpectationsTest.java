package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.performance.Expectations.Expected;
import org.openfitnessframework.off.core.model.Outcome;

/** PROJ-10 AC-11, AC-12: what each statement must report, and the cap rule. */
class ExpectationsTest {

  @Test
  void theValidDatasetPassesEverything() throws Exception {
    var expected = Expectations.of(Datasets.load().get(Size.FULL, Variant.VALID));
    assertThat(expected)
        .extracting(Expected::statement)
        .containsExactlyElementsOf(StatementsFile.NAMES);
    assertThat(expected.get(0).outcome()).isEqualTo(Outcome.PASSED);
    assertThat(expected.get(1).value()).isEqualTo("1");
    assertThat(expected.get(2).outcome()).isEqualTo(Outcome.PASSED);
    assertThat(expected.get(3).outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void theDefectVariantFailsWithThePlantedCounts() throws Exception {
    var expected = Expectations.of(Datasets.load().get(Size.FULL, Variant.DEFECTS));
    assertThat(expected.get(0).outcome()).isEqualTo(Outcome.FAILED);
    assertThat(expected.get(1).value()).isEqualTo("0.999");
    assertThat(expected.get(0).counts())
        .anySatisfy(c ->
            assertThat(c)
                .isEqualTo(new Expectations.Count("/counts/errors", "schema errors", 100)));
    assertThat(expected.get(1).counts())
        .anySatisfy(c ->
            assertThat(c.pointer().equals("/counts/invalidValues") && c.planted() == 4000)
                .isTrue());
    assertThat(expected.get(2).counts())
        .anySatisfy(c ->
            assertThat(c.pointer().equals("/counts/unresolved") && c.planted() == 1000).isTrue());
    assertThat(expected.get(3).counts())
        .anySatisfy(
            c -> assertThat(c.pointer().equals("/counts/beyond") && c.planted() == 1000).isTrue())
        .anySatisfy(c ->
            assertThat(c.pointer().equals("/counts/endsAssessed") && c.planted() == 1_999_000)
                .isTrue());
  }

  @Test
  void theCapsHold() {
    String ok =
        "{\"counts\": {\"groupsOmitted\": 0, \"truncated\": true}, \"groups\": [{\"code\": \"A\","
            + " \"count\": 1000, \"occurrences\": ["
            + "{},".repeat(99)
            + "{}]}]}";
    assertThat(Expectations.caps("x", JsonTree.parse(ok.getBytes(StandardCharsets.UTF_8), "ok")))
        .isEmpty();
    String notTruncated = ok.replace("\"truncated\": true", "\"truncated\": false");
    assertThat(
            Expectations.caps(
                "x", JsonTree.parse(notTruncated.getBytes(StandardCharsets.UTF_8), "t")))
        .containsExactly("x: truncated is false, expected true");
    String tooMany = ok.replace("{}]}]}", "{}, {}]}]}");
    assertThat(
            Expectations.caps("x", JsonTree.parse(tooMany.getBytes(StandardCharsets.UTF_8), "m")))
        .containsExactly("x: group A lists 101 of 1000 occurrences, expected 100");
  }

  @Test
  void theShareIsTruncatedLikeTheCheck() {
    assertThat(Expectations.share(987, 1000)).isEqualTo("0.987");
    assertThat(Expectations.share(2, 3)).isEqualTo("0.666666666666");
    assertThat(Expectations.share(5, 5)).isEqualTo("1");
    assertThat(Expectations.share(0, 5)).isEqualTo("0");
  }
}
