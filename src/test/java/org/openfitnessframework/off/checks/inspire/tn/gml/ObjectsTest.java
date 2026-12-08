package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.List;
import javax.xml.namespace.QName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-10 to AC-13, EC-7 and EC-11: objects and the id index. */
class ObjectsTest {

  private static final String TN = "http://inspire.ec.europa.eu/schemas/tn-ro/4.0";

  @TempDir Path dir;

  @Test
  void indexesEveryElementWithAGml32IdWithItsLocationAndRole() throws Exception {
    Streamed result =
        Streamed.read(
            GmlReader.create(),
            SnapshotFiles.of(Fixtures.dir("road-network"), List.of("roads.gml")));
    assertThat(result.objects())
        .extracting(
            GmlObject::gmlId,
            GmlObject::line,
            GmlObject::column,
            GmlObject::member,
            GmlObject::enclosingGmlId)
        .containsExactly(
            tuple("RoadLink_1", 7, 5, true, null),
            tuple("RoadLink_1_geom", 18, 9, false, "RoadLink_1"),
            tuple("FormOfWay_1", 28, 5, true, null),
            tuple("RoadNode_1", 39, 5, true, null),
            tuple("RoadNode_1_geom", 41, 21, false, "RoadNode_1"),
            tuple("RoadNetwork_1", 45, 5, true, null));
    GmlObject link = result.objectsById("RoadLink_1").get(0);
    assertThat(link.element()).isEqualTo(new QName(TN, "RoadLink"));
    assertThat(link.index()).isZero();
    assertThat(link.enclosingIndex()).isEqualTo(-1);
    assertThat(link.validId()).isTrue();
    assertThat(link.fromIncompleteFile()).isFalse();
    assertThat(result.object(1).enclosingIndex()).isZero();
    assertThat(result.object(1).element()).isEqualTo(new QName(Snapshots.GML, "LineString"));
  }

  @Test
  void membersAreTheRootAndChildrenOfItsPropertiesEverythingElseIsNested() {
    Streamed result =
        Snapshots.readOne(
            dir,
            "<base:SpatialDataSet"
                + Snapshots.NS
                + " gml:id=\"set\">"
                + "<base:member><tn:Link gml:id=\"m1\">"
                + "<tn:prop><tn:Feature gml:id=\"byValue\"><tn:p><tn:Deep gml:id=\"deep\"/></tn:p>"
                + "</tn:Feature></tn:prop></tn:Link></base:member>"
                + "<gml:featureMembers><tn:A gml:id=\"m2\"/><tn:B gml:id=\"m3\"/></gml:featureMembers>"
                + "<tn:direct gml:id=\"child\"/>"
                + "<base:member><tn:NoId><tn:p><tn:Inner gml:id=\"orphan\"/></tn:p></tn:NoId>"
                + "</base:member>"
                + "</base:SpatialDataSet>");
    assertThat(result.objects())
        .extracting(GmlObject::gmlId, GmlObject::member, GmlObject::enclosingGmlId)
        .containsExactly(
            tuple("set", true, null),
            tuple("m1", true, "set"),
            tuple("byValue", false, "m1"),
            tuple("deep", false, "byValue"),
            tuple("m2", true, "set"),
            tuple("m3", true, "set"),
            tuple("child", false, "set"),
            tuple("orphan", false, "set"));
  }

  @Test
  void invalidIdsAreReportedAndNotIndexed() {
    Streamed result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "<wfs:member><tn:A gml:id=\"\"/></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"1abc\"/></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"a b\"/></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"a:b\"/></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"ok_é-1.x·\"><tn:p><tn:B gml:id=\" x\"/>"
                    + "</tn:p></tn:A></wfs:member>"));
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .containsOnly(ProblemCode.INVALID_GML_ID)
        .hasSize(5);
    assertThat(result.files()).extracting(FileResult::outcome).containsExactly(FileOutcome.READ);
    assertThat(result.problems()).allMatch(ReadingProblem::hasLocation);
    assertThat(result.objects()).hasSize(6);
    assertThat(result.objects()).filteredOn(GmlObject::validId).hasSize(1);
    assertThat(result.objectsById("a b")).isEmpty();
    assertThat(result.objectsById("1abc")).isEmpty();
    assertThat(result.objects().get(5).enclosingGmlId()).isEqualTo("ok_é-1.x·");
    assertThat(result.problems().get(0).message()).doesNotContain("1abc").doesNotContain("a b");
  }

  @Test
  void duplicatesInOneFileAreReportedAndKept() {
    Streamed result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "\n<wfs:member><tn:A gml:id=\"x\"/></wfs:member>"
                    + "\n<wfs:member><tn:A gml:id=\"x\"/></wfs:member>"
                    + "\n<wfs:member><tn:A gml:id=\"x\"/></wfs:member>"));
    assertThat(result.problems())
        .extracting(
            ReadingProblem::code,
            ReadingProblem::line,
            ReadingProblem::column,
            ReadingProblem::firstLine,
            ReadingProblem::firstColumn,
            ReadingProblem::gmlId)
        .containsExactly(
            tuple(ProblemCode.DUPLICATE_GML_ID, 3, 13, 2, 13, "x"),
            tuple(ProblemCode.DUPLICATE_GML_ID, 4, 13, 2, 13, "x"));
    assertThat(result.problems().get(0).message())
        .isEqualTo(
            "DUPLICATE_GML_ID in data.gml at line 3, column 13: gml:id x first used at line 2,"
                + " column 13");
    assertThat(result.objectsById("x")).extracting(GmlObject::line).containsExactly(2, 3, 4);
    assertThat(result.objectsById("data.gml", "x")).hasSize(3);
    assertThat(result.idsInSeveralFiles()).isZero();
  }

  @Test
  void theSameIdInSeveralFilesIsCountedNotReported() {
    String a =
        Snapshots.collection("<wfs:member><tn:A gml:id=\"x\"/><tn:A gml:id=\"y\"/></wfs:member>");
    String b =
        Snapshots.collection("<wfs:member><tn:A gml:id=\"x\"/><tn:A gml:id=\"z\"/></wfs:member>");
    Streamed result =
        Snapshots.read(
            Snapshots.in(dir).file("a.gml", a).file("b.gml", b).file("c.gml", a).directory());
    assertThat(result.problems()).isEmpty();
    assertThat(result.idsInSeveralFiles()).isEqualTo(2);
    assertThat(result.objectsById("x"))
        .extracting(GmlObject::file)
        .containsExactly("a.gml", "b.gml", "c.gml");
    assertThat(result.objectsById("b.gml", "x"))
        .singleElement()
        .extracting(GmlObject::file)
        .isEqualTo("b.gml");
    assertThat(result.objectsById("d.gml", "x")).isEmpty();
    assertThat(result.objectsById("nope")).isEmpty();
  }

  @Test
  void keepsTheFirstProblemsPerCodeAndCountsAll() {
    StringBuilder members = new StringBuilder();
    int n = GmlSnapshot.KEPT_PER_CODE + 5;
    for (int i = 0; i < n; i++) {
      members.append("\n<tn:A gml:id=\"").append(i).append("\"/><tn:B gml:id=\"d\"/>");
    }
    Streamed result =
        Snapshots.readOne(dir, Snapshots.collection("<wfs:member>" + members + "</wfs:member>"));
    assertThat(result.problemCount(ProblemCode.INVALID_GML_ID)).isEqualTo(n);
    assertThat(result.problemCount(ProblemCode.DUPLICATE_GML_ID)).isEqualTo(n - 1);
    List<ReadingProblem> invalid =
        result.problems().stream().filter(p -> p.code() == ProblemCode.INVALID_GML_ID).toList();
    assertThat(invalid).hasSize(GmlSnapshot.KEPT_PER_CODE);
    assertThat(invalid.get(0).line()).isEqualTo(2);
    assertThat(invalid.get(invalid.size() - 1).line()).isEqualTo(GmlSnapshot.KEPT_PER_CODE + 1);
    assertThat(result.problems()).hasSize(2 * GmlSnapshot.KEPT_PER_CODE);
  }

  @Test
  void objectAccessChecksTheIndex() {
    Streamed result = Snapshots.readOne(dir, Snapshots.collection(""));
    assertThatThrownBy(() -> result.object(0)).isInstanceOf(IndexOutOfBoundsException.class);
    assertThat(result.file("data.gml")).isPresent();
    assertThat(result.file("other.gml")).isEmpty();
    assertThat(result.snapshotFiles().paths()).containsExactly("data.gml");
  }
}
