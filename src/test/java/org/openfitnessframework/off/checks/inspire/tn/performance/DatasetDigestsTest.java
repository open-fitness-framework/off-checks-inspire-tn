package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Dataset;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;

/**
 * PROJ-10 AC-6 to AC-8: the generator reproduces the recorded small configuration byte for byte
 * (both variants), whatever the number of threads; and every recorded size has the shape the spec
 * asks for. A change to the generator therefore fails here until datasets.json is rewritten with
 * {@code PerformanceMain record} in the same pull request (EC-4).
 */
class DatasetDigestsTest {

  @TempDir Path dir;

  @ParameterizedTest
  @EnumSource(Variant.class)
  void theSmallConfigurationMatchesItsRecordedDigests(Variant variant) throws Exception {
    Recorded recorded = Datasets.load().get(Size.SMALL, variant);
    Dataset dataset =
        RoadDatasetGenerator.generate(dir, Size.SMALL, Datasets.load().seed(), variant, 3);
    assertThat(FileDigests.compare(dir, recorded, 2)).isEmpty();
    assertThat(dataset.files()).isEqualTo(recorded.names());
    assertThat(dataset.objects()).isEqualTo(recorded.objects());
    assertThat(dataset.planted()).isEqualTo(recorded.planted());
  }

  @Test
  void theBytesDoNotDependOnTheThreads() throws Exception {
    Path one = dir.resolve("one");
    Path four = dir.resolve("four");
    Dataset a = RoadDatasetGenerator.generate(one, Size.SMALL, 7L, Variant.DEFECTS, 1);
    RoadDatasetGenerator.generate(four, Size.SMALL, 7L, Variant.DEFECTS, 4);
    assertThat(FileDigests.sha256(one, a.files(), 1))
        .isEqualTo(FileDigests.sha256(four, a.files(), 4));
  }

  @Test
  void anotherSeedGivesOtherBytes() throws Exception {
    Recorded recorded = Datasets.load().get(Size.SMALL, Variant.VALID);
    RoadDatasetGenerator.generate(dir, Size.SMALL, recorded.seed() + 1, Variant.VALID, 2);
    assertThat(FileDigests.compare(dir, recorded, 2)).isNotEmpty();
  }

  @Test
  void aChangedFileIsNamed() throws Exception {
    Recorded recorded = Datasets.load().get(Size.SMALL, Variant.VALID);
    RoadDatasetGenerator.generate(dir, Size.SMALL, recorded.seed(), Variant.VALID, 2);
    Files.writeString(
        dir.resolve("road-network.gml"),
        "\n",
        StandardCharsets.UTF_8,
        java.nio.file.StandardOpenOption.APPEND);
    Files.writeString(dir.resolve("extra.gml"), "x", StandardCharsets.UTF_8);
    Files.delete(dir.resolve("road-nodes-r01.gml"));
    assertThat(FileDigests.compare(dir, recorded, 2))
        .hasSize(3)
        .anySatisfy(p -> assertThat(p).startsWith("road-network.gml: SHA-256 "))
        .anySatisfy(p -> assertThat(p).startsWith("road-nodes-r01.gml: missing"))
        .anySatisfy(p -> assertThat(p).startsWith("extra.gml: not in the recorded dataset"));
  }

  @ParameterizedTest
  @EnumSource(Size.class)
  void everyRecordedSizeHasTheShapeOfTheSpec(Size size) throws Exception {
    Recorded valid = Datasets.load().get(size, Variant.VALID);
    Recorded defects = Datasets.load().get(size, Variant.DEFECTS);
    long n = size.links();
    // AC-6: links, about 0.85 nodes per link, one of each network property per link, at most
    // 100 files split by feature type and region.
    assertThat(valid.objects())
        .containsEntry("tn-ro:RoadLink", n)
        .containsEntry("tn-ro:FormOfWay", n)
        .containsEntry("tn-ro:RoadSurfaceCategory", n)
        .containsEntry("tn:TrafficFlowDirection", n)
        .containsEntry("tn:AccessRestriction", n)
        .containsEntry("tn:TransportNetwork", 1L);
    assertThat(valid.objects().get("tn-ro:RoadNode")).isBetween(n * 84 / 100, n * 86 / 100);
    assertThat(valid.files()).hasSize(6 * size.regions() + 1).hasSizeLessThanOrEqualTo(100);
    assertThat(defects.objects()).isEqualTo(valid.objects());
    // AC-6: about 5 GB at the design target, i.e. about 5,000 bytes per link at every size.
    assertThat(valid.bytes() / (double) n).isBetween(4500.0, 5500.0);
    // AC-7: the planted shares.
    assertThat(valid.planted().wrongCodeTotal()).isZero();
    assertThat(valid.planted().danglingNodeReferences()).isZero();
    assertThat(valid.planted().movedEnds()).isZero();
    assertThat(valid.planted().schemaErrors()).isZero();
    assertThat(defects.planted().wrongCodeTotal() * 1000).isEqualTo(4 * n); // 0.1 % of 4n values
    assertThat(defects.planted().danglingNodeReferences() * 2000).isEqualTo(2 * n); // 0.05 %
    assertThat(defects.planted().movedEnds() * 2000).isEqualTo(2 * n); // 0.05 % of the ends
    assertThat(defects.planted().schemaErrors()).isEqualTo(100);
    assertThat(Expectations.share(4 * n - defects.planted().wrongCodeTotal(), 4 * n))
        .isEqualTo("0.999");
  }

  @Test
  void linksHaveTwelvePositionsOnAverageInEtrs89() throws Exception {
    RoadDatasetGenerator.generate(dir, Size.SMALL, Datasets.load().seed(), Variant.VALID, 2);
    long links = 0;
    long positions = 0;
    Pattern posList = Pattern.compile("<gml:posList srsDimension=\"2\">([^<]*)</gml:posList>");
    for (String f : new String[] {"road-links-r00.gml", "road-links-r01.gml"}) {
      String text = Files.readString(dir.resolve(f), StandardCharsets.UTF_8);
      Matcher m = posList.matcher(text);
      while (m.find()) {
        links++;
        positions += m.group(1).trim().split(" ", -1).length / 2;
      }
      assertThat(text).contains("srsName=\"http://www.opengis.net/def/crs/EPSG/0/4258\"");
      assertThat(text).contains("<net:inspireId>");
      assertThat(text).contains("xlink:href=\"road-nodes-r0");
    }
    assertThat(links).isEqualTo(1000);
    assertThat(positions / (double) links).isBetween(11.5, 12.5);
  }
}
