package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.namespace.QName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-18 to AC-22, EC-8 to EC-10 and EC-14: references and void properties. */
class ReferencesTest {

  private static final String NET = "http://inspire.ec.europa.eu/schemas/net/4.0";

  @TempDir Path dir;

  @Test
  void deliversEveryXlinkHrefWithLocationEnclosingObjectAndForm() throws Exception {
    List<Path> opened = new ArrayList<>();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) -> {
              opened.add(file.getFileName());
              return files.open(file);
            });
    Streamed result =
        Streamed.read(
            reader,
            SnapshotFiles.of(Fixtures.dir("road-network"), List.of("roads.gml", "nodes.gml")));
    List<Reference> refs = result.references();
    assertThat(refs)
        .extracting(
            Reference::file,
            Reference::line,
            Reference::column,
            r -> r.element().getLocalPart(),
            Reference::enclosingGmlId,
            Reference::value,
            Reference::form)
        .containsExactly(
            tuple(
                "roads.gml",
                16,
                7,
                "inNetwork",
                "RoadLink_1",
                "#RoadNetwork_1",
                ReferenceForm.LOCAL_FRAGMENT),
            tuple(
                "roads.gml",
                23,
                7,
                "startNode",
                "RoadLink_1",
                "#RoadNode_1",
                ReferenceForm.LOCAL_FRAGMENT),
            tuple(
                "roads.gml",
                24,
                7,
                "endNode",
                "RoadLink_1",
                "nodes.gml#RoadNode_2",
                ReferenceForm.FILE_FRAGMENT),
            tuple(
                "roads.gml",
                31,
                11,
                "element",
                "FormOfWay_1",
                "#RoadLink_1",
                ReferenceForm.LOCAL_FRAGMENT),
            tuple(
                "roads.gml",
                34,
                7,
                "formOfWay",
                "FormOfWay_1",
                "http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway",
                ReferenceForm.ABSOLUTE),
            tuple(
                "roads.gml",
                46,
                7,
                "elements",
                "RoadNetwork_1",
                "https://data.example.org/tn/roads.gml#RoadLink_1",
                ReferenceForm.ABSOLUTE_FRAGMENT),
            tuple(
                "roads.gml",
                47,
                7,
                "elements",
                "RoadNetwork_1",
                "../outside.gml#RoadLink_9",
                ReferenceForm.OUTSIDE_SNAPSHOT));
    Reference end = refs.get(2);
    assertThat(end.element()).isEqualTo(new QName(NET, "endNode"));
    assertThat(end.resolvedPath()).isEqualTo("nodes.gml");
    assertThat(end.listed()).isTrue();
    assertThat(end.fragment()).isEqualTo("RoadNode_2");
    assertThat(end.enclosingIndex()).isEqualTo(result.objectsById("RoadLink_1").get(0).index());
    assertThat(end.fromIncompleteFile()).isFalse();
    // AC-20: nothing resolved, no other file opened for a reference (each file once per pass)
    assertThat(opened)
        .containsExactly(
            Path.of("nodes.gml"), Path.of("roads.gml"), Path.of("nodes.gml"), Path.of("roads.gml"));
  }

  @Test
  void onlyHrefsInTheXlinkNamespaceAreReferencesAndOtherXlinkAttributesChangeNothing() {
    String withExtras =
        Snapshots.collection(
            "<wfs:member><tn:A gml:id=\"a\">"
                + "<tn:p href=\"#plain\"/>"
                + "<tn:q gml:href=\"#gml\"/>"
                + "<tn:r xlink:href=\"#x\" xlink:title=\"T\" xlink:role=\"urn:r\" xlink:type=\"simple\""
                + " xlink:arcrole=\"urn:a\" xlink:show=\"new\" xlink:actuate=\"onLoad\"/>"
                + "</tn:A></wfs:member>");
    String without =
        Snapshots.collection(
            "<wfs:member><tn:A gml:id=\"a\">"
                + "<tn:p href=\"#plain\"/>"
                + "<tn:q gml:href=\"#gml\"/>"
                + "<tn:r xlink:href=\"#x\"/>"
                + "</tn:A></wfs:member>");
    Streamed a =
        Snapshots.read(Snapshots.in(dir.resolve("a")).file("d.gml", withExtras).single("d.gml"));
    Streamed b =
        Snapshots.read(Snapshots.in(dir.resolve("b")).file("d.gml", without).single("d.gml"));
    assertThat(a.references()).extracting(Reference::value).containsExactly("#x");
    assertThat(a.references())
        .extracting(Reference::value, Reference::form, Reference::enclosingGmlId)
        .isEqualTo(
            b.references().stream()
                .map(r -> tuple(r.value(), r.form(), r.enclosingGmlId()))
                .toList());
  }

  @Test
  void referencesOutsideObjectsAndOnObjectsThemselves() {
    Streamed result =
        Snapshots.readOne(
            dir,
            "<wfs:FeatureCollection"
                + Snapshots.NS
                + " xlink:href=\" #top \">"
                + "<wfs:member><tn:A gml:id=\"a\" xlink:href=\"data.gml#self\"/></wfs:member>"
                + "</wfs:FeatureCollection>");
    assertThat(result.references())
        .extracting(
            Reference::value,
            Reference::form,
            Reference::enclosingIndex,
            Reference::enclosingGmlId,
            Reference::fragment,
            Reference::resolvedPath,
            Reference::listed)
        .containsExactly(
            tuple(" #top ", ReferenceForm.LOCAL_FRAGMENT, -1, null, "top", null, false),
            tuple("data.gml#self", ReferenceForm.FILE_FRAGMENT, 0, "a", "self", "data.gml", true));
  }

  @Test
  void aSiblingOfASingleFileIsAFileReferenceThatIsNotListed() {
    Streamed result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "<wfs:member><tn:A gml:id=\"a\"><tn:b xlink:href=\"other.gml#x\"/>"
                    + "<tn:c xlink:href=\"../up.gml\"/><tn:d xlink:href=\"http://a b\"/>"
                    + "<tn:e xlink:href=\"\"/></tn:A></wfs:member>"));
    assertThat(result.references())
        .extracting(Reference::form, Reference::resolvedPath, Reference::listed)
        .containsExactly(
            tuple(ReferenceForm.FILE_FRAGMENT, "other.gml", false),
            tuple(ReferenceForm.OUTSIDE_SNAPSHOT, null, false),
            tuple(ReferenceForm.INVALID, null, false),
            tuple(ReferenceForm.INVALID, null, false));
  }

  @Test
  void deliversVoidPropertiesWithTheirNilReason() throws Exception {
    Streamed roads =
        Streamed.read(
            GmlReader.create(),
            SnapshotFiles.of(Fixtures.dir("road-network"), List.of("roads.gml")));
    assertThat(roads.voidProperties())
        .extracting(
            VoidProperty::line,
            VoidProperty::column,
            v -> v.element().getLocalPart(),
            VoidProperty::enclosingGmlId,
            VoidProperty::nilReason,
            VoidProperty::xsiNil)
        .containsExactly(
            tuple(15, 7, "beginLifespanVersion", "RoadLink_1", "other:unpopulated", true),
            tuple(35, 7, "validTo", "FormOfWay_1", "unknown", false));

    Streamed result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "<wfs:member xsi:nil=\"1\"/>"
                    + "<wfs:member><tn:A gml:id=\"a\">"
                    + "<tn:nilTrue xsi:nil=\" true \"/>"
                    + "<tn:nilFalse xsi:nil=\"false\" nilReason=\"x\">text</tn:nilFalse>"
                    + "<tn:withContent nilReason=\"unknown\">value</tn:withContent>"
                    + "<tn:withChild nilReason=\"unknown\"><tn:c/></tn:withChild>"
                    + "<tn:whitespace nilReason=\"missing\"> \n <!-- c --> </tn:whitespace>"
                    + "<tn:nilWithContent xsi:nil=\"true\">x</tn:nilWithContent>"
                    + "<tn:namespaced gml:nilReason=\"no\"/>"
                    + "<tn:B gml:id=\"b\" nilReason=\"withheld\"/>"
                    + "</tn:A></wfs:member>"));
    assertThat(result.voidProperties())
        .extracting(
            v -> v.element().getLocalPart(),
            VoidProperty::enclosingGmlId,
            VoidProperty::nilReason,
            VoidProperty::xsiNil,
            VoidProperty::enclosingIndex)
        .containsExactly(
            tuple("member", null, null, true, -1),
            tuple("nilTrue", "a", null, true, 0),
            tuple("whitespace", "a", "missing", false, 0),
            tuple("nilWithContent", "a", null, true, 0),
            tuple("B", "b", "withheld", false, 1));
    assertThat(result.voidProperties()).noneMatch(VoidProperty::fromIncompleteFile);
  }
}
