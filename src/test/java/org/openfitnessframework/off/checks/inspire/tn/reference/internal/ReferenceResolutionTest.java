package org.openfitnessframework.off.checks.inspire.tn.reference.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.NET;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.TN_RO;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.entry;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.formOfWay;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.gml;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.link;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.member;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.name;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.node;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.setup;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.string;
import static org.openfitnessframework.off.checks.inspire.tn.reference.internal.Runs.types;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;

/** AC-5 to AC-19 and the edge cases, run directly through the check. */
class ReferenceResolutionTest {

  @TempDir Path tmp;

  private static String network() {
    return gml(
        link("RoadLink_1", "#RoadNode_1", "#RoadNode_2"),
        node("RoadNode_1"),
        node("RoadNode_2"),
        formOfWay("FormOfWay_1", "#RoadLink_1"));
  }

  @Test
  void aValidNetworkPassesWithCountsPerEntry() throws Exception {
    Runs.Run run = setup().file("road.gml", network()).nodeEntries().run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.result().limitations()).isEmpty();
    assertThat(run.detail("checked")).isEqualTo(3);
    assertThat(run.detail("resolved")).isEqualTo(3);
    assertThat(run.entryCount(0, "checked")).isEqualTo(1);
    assertThat(run.entryCount(2, "resolved")).isEqualTo(1);
    assertThat(run.count("groups")).isZero();
    assertThat(run.evidence())
        .contains(
            "\"definition\": \"https://open-fitness-framework.org/defs/xml-reference-resolution/1.0\"")
        .contains("\"fragmentScope\": \"file\"")
        .contains("\"internalUriPrefixes\": []")
        .contains("\"outcome\": \"READ\"");
  }

  @Test
  void aMissingNodeFailsWithOneGroupListingTheTargetAndItsPath() throws Exception {
    Runs.Run run =
        setup()
            .file(
                "road.gml",
                gml(link("RoadLink_1", "#RoadNode_9", "#RoadNode_2"), node("RoadNode_2")))
            .nodeEntries()
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.codes()).containsExactly("TARGET_NOT_FOUND");
    assertThat(run.messages()).containsExactly("net:startNode: target not found");
    var o = run.occurrences(0).get(0);
    assertThat(string(member(o, "target"))).isEqualTo("#RoadNode_9");
    assertThat(string(member(o, "path")))
        .isEqualTo("tn-ro:RoadLink[@gml:id='RoadLink_1']/net:startNode");
    assertThat(string(member(o, "file"))).isEqualTo("road.gml");
    assertThat(Runs.number(member(o, "line"))).isEqualTo(4);
    assertThat(run.entryCount(0, "unresolvedByCode", "TARGET_NOT_FOUND")).isEqualTo(1);
    assertThat(run.entryCount(0, "unresolved")).isEqualTo(1);
    assertThat(run.evidence()).contains("\"net\": \"" + NET + "\"");
  }

  @Test
  void aNodeReferenceToALinkIsWrongTargetTypeNamingBothTypes() throws Exception {
    Runs.Run run =
        setup()
            .file(
                "road.gml",
                gml(
                    link("RoadLink_1", "#RoadNode_1", "#RoadLink_2"),
                    link("RoadLink_2", "#RoadNode_1", "#RoadNode_1"),
                    node("RoadNode_1")))
            .nodeEntries()
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.codes()).containsExactly("WRONG_TARGET_TYPE");
    assertThat(run.messages())
        .containsExactly("net:endNode: target is a tn-ro:RoadLink, expected tn-ro:RoadNode");
  }

  @Test
  void aWrongTypeWithSeveralAllowedTypesNamesThemAll() throws Exception {
    Runs.Run run =
        setup()
            .file("road.gml", gml(formOfWay("F1", "#F2"), formOfWay("F2", "#F1")))
            .nodeEntries()
            .run(tmp);
    assertThat(run.messages())
        .containsExactly(
            "net:element: target is a tn-ro:FormOfWay, expected tn-ro:RoadLink or tn-ro:RoadNode");
    assertThat(Runs.number(member(run.groups().get(0), "count"))).isEqualTo(2);
  }

  @Test
  void otherCodesAndInvalidReferencesFail() throws Exception {
    Runs.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    link("L1", "missing.gml#N1", "a.gml"),
                    link("L2", "", "#N1"),
                    node("N1"),
                    node("N1")))
            .entry(entry(NET, "startNode"))
            .entry(entry(NET, "endNode"))
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.codes())
        .containsExactly(
            "TARGET_FILE_NOT_IN_SNAPSHOT", "NO_FRAGMENT", "INVALID_REFERENCE", "AMBIGUOUS_TARGET");
    assertThat(run.count("invalid")).isEqualTo(1);
    assertThat(run.count("unresolved")).isEqualTo(3);
    assertThat(run.messages())
        .contains(
            "net:startNode: reference is not a valid URI reference",
            "net:endNode: target is ambiguous, several objects match");
    assertThat(run.evidence()).doesNotContain("DUPLICATE_GML_ID");
  }

  @Test
  void externalReferencesAreCountedPerFormAndNeverFindings() throws Exception {
    Runs.Run run =
        setup()
            .file(
                "d/a.gml",
                gml(
                    link("L1", "../../x.gml#N1", "https://data.example.org/N1"),
                    link("L2", "urn:x:y:z", "https://data.example.org/a.gml#N1")))
            .entry(entry(NET, "startNode"))
            .entry(entry(NET, "endNode"))
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.count("external")).isEqualTo(4);
    assertThat(run.entryCount(0, "externalByForm", "OUTSIDE_SNAPSHOT")).isEqualTo(1);
    assertThat(run.entryCount(0, "externalByForm", "ABSOLUTE")).isEqualTo(1);
    assertThat(run.entryCount(1, "externalByForm", "ABSOLUTE")).isEqualTo(1);
    assertThat(run.entryCount(1, "externalByForm", "ABSOLUTE_FRAGMENT")).isEqualTo(1);
    assertThat(run.groups()).isEmpty();
  }

  @Test
  void featureTypesSelectByTheNearestEnclosingObjectAndOthersAreIgnored() throws Exception {
    String data =
        gml(
            formOfWay("F1", "#missing"),
            "<tn-ro:RoadNetwork gml:id=\"N\"><net:element xlink:href=\"#missing\"/>"
                + "</tn-ro:RoadNetwork>",
            "<tn-ro:RoadLink gml:id=\"L\"><net:inNetwork xlink:href=\"#missing\"/></tn-ro:RoadLink>");
    Runs.Run run =
        setup()
            .file("a.gml", data)
            .entry(entry(NET, "element", types("featureTypes", "FormOfWay")))
            .run(tmp);
    assertThat(run.count("checked")).isEqualTo(1);
    assertThat(run.occurrences(0).get(0).toString()).contains("FormOfWay[@gml:id='F1']");
    assertThat(string(member(run.occurrences(0).get(0), "path")))
        .isEqualTo("tn-ro:FormOfWay[@gml:id='F1']/net:networkRef/net:NetworkReference/net:element");
  }

  @Test
  void aPropertyElementWithItsOwnGmlIdIsSelectedByItsEnclosingObject() throws Exception {
    String data =
        gml(
            "<tn-ro:FormOfWay gml:id=\"F1\"><net:element gml:id=\"E1\" xlink:href=\"#F1\"/>"
                + "</tn-ro:FormOfWay>",
            "<net:element gml:id=\"E2\" xlink:href=\"#E2\"/>");
    Runs.Run run =
        setup()
            .file("a.gml", data)
            .entry(entry(NET, "element", types("featureTypes", "FormOfWay")))
            .run(tmp);
    assertThat(run.count("checked")).isEqualTo(1);
    assertThat(run.count("resolved")).isEqualTo(1);
  }

  @Test
  void disjointFeatureTypesMayShareAPropertyAndEachReferenceIsCheckedOnce() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", network())
            .entry(
                entry(
                    NET,
                    "element",
                    types("featureTypes", "FormOfWay"),
                    types("targetTypes", "RoadLink")))
            .entry(
                entry(
                    NET,
                    "element",
                    types("featureTypes", "RoadNetwork"),
                    types("targetTypes", "RoadNode")))
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.count("checked")).isEqualTo(1);
    assertThat(run.entryCount(0, "checked")).isEqualTo(1);
    assertThat(run.entryCount(1, "checked")).isZero();
  }

  @Test
  void voidPropertiesAreOnlyCountedAndAloneAreInapplicable() throws Exception {
    String data =
        gml(
            "<tn-ro:RoadLink gml:id=\"L1\"><net:startNode xsi:nil=\"true\" nilReason=\"unknown\"/>"
                + "<net:endNode nilReason=\"unknown\" xlink:href=\"#nowhere\"/></tn-ro:RoadLink>");
    Runs.Run run = setup().file("a.gml", data).nodeEntries().run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.INAPPLICABLE);
    assertThat(run.count("void")).isEqualTo(2);
    assertThat(run.count("checked")).isZero();
    assertThat(run.detail("void")).isEqualTo(2);
  }

  @Test
  void aPropertyThatDoesNotOccurIsInapplicable() throws Exception {
    Runs.Run run = setup().file("a.gml", network()).entry(entry(TN_RO, "nothing")).run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.INAPPLICABLE);
    assertThat(run.result().limitations()).isEmpty();
  }

  @Test
  void anEmptyDirectorySnapshotIsInapplicable() throws Exception {
    Runs.Run run = setup().nodeEntries().run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.INAPPLICABLE);
  }

  @Test
  void splitDataNeedsSnapshotScope() throws Exception {
    Runs.Setup split =
        setup()
            .file("links.gml", gml(link("RoadLink_1", "#RoadNode_1", "#RoadNode_2")))
            .file("nodes.gml", gml(node("RoadNode_1"), node("RoadNode_2")))
            .nodeEntries();
    Runs.Run file = split.run(tmp);
    assertThat(file.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(file.codes()).containsExactly("TARGET_NOT_FOUND", "TARGET_NOT_FOUND");
    Runs.Run snapshot = split.parameter("\"fragmentScope\": \"snapshot\"").run(tmp);
    assertThat(snapshot.outcome()).isEqualTo(Outcome.PASSED);
    assertThat(snapshot.evidence()).contains("\"fragmentScope\": \"snapshot\"");
  }

  @Test
  void identifierRulesResolveUriReferencesAndCountIdentifiers() throws Exception {
    String rule =
        "\"identifierRules\": [{\"property\": "
            + name(NET, "inspireId")
            + ", \"parts\": ["
            + name(Runs.BASE, "namespace")
            + ", "
            + name(Runs.BASE, "localId")
            + "], \"template\": \"{namespace}/{localId}\"}]";
    Runs.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    link(
                        "RoadLink_1",
                        "https://data.example.org/tn/RoadNode_1",
                        "https://data.example.org/tn/RoadNod_2"),
                    node("RoadNode_1"),
                    node("RoadNode_2"),
                    "<tn-ro:RoadNode gml:id=\"X\"><net:inspireId/></tn-ro:RoadNode>"))
            .nodeEntries()
            .parameter("\"internalUriPrefixes\": [\"https://data.example.org/tn/\"]")
            .parameter(rule)
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.codes()).containsExactly("TARGET_NOT_FOUND");
    assertThat(string(member(run.occurrences(0).get(0), "target")))
        .isEqualTo("https://data.example.org/tn/RoadNod_2");
    assertThat(Runs.number(member(run.json(), "identifiers", "objectsWithIdentifiers")))
        .isEqualTo(2);
    assertThat(run.evidence()).contains("\"matched\": 2").contains("\"partsMissing\": 1");
  }

  @Test
  void overlappingEntriesAreAnExecutionErrorWithoutReading() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", network())
            .entry(entry(NET, "element"))
            .entry(entry(NET, "element", types("featureTypes", "FormOfWay")))
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.result().reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(run.result().limitations()).containsExactly("CHECK_PARAMETERS_INVALID");
    assertThat(run.evidence())
        .contains("\"limitation\": \"CHECK_PARAMETERS_INVALID\"")
        .contains("\"properties\": [\n      0,\n      1\n    ]")
        .contains("\"files\": 0");
  }

  @Test
  void overlappingFeatureTypesAreAnExecutionError() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", network())
            .entry(entry(NET, "element", types("featureTypes", "RoadLink", "FormOfWay")))
            .entry(entry(NET, "element", types("featureTypes", "FormOfWay")))
            .run(tmp);
    assertThat(run.result().limitations()).containsExactly("CHECK_PARAMETERS_INVALID");
  }

  @Test
  void anInvalidIdentifierRuleIsAnExecutionError() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", network())
            .nodeEntries()
            .parameter(
                "\"identifierRules\": [{\"property\": "
                    + name(NET, "inspireId")
                    + ", \"parts\": ["
                    + name(Runs.BASE, "localId")
                    + "], \"template\": \"{namespace}/{localId}\"}]")
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.result().reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(run.result().limitations()).containsExactly("CHECK_PARAMETERS_INVALID");
    assertThat(run.evidence()).contains("\"identifierRule\": 0").contains("\"partsMissing\": 0");
  }

  @Test
  void anInvalidCheckConfigurationComesFirst() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", network())
            .entry(entry(NET, "element"))
            .entry(entry(NET, "element"))
            .configuration("{\"maxErrorGroups\": 0}")
            .run(tmp);
    assertThat(run.result().limitations()).containsExactly("CHECK_CONFIGURATION_INVALID");
    assertThat(run.evidence()).contains("\"member\": \"maxErrorGroups\"");
  }

  @Test
  void aMalformedFileGivesInconclusiveAndAReadingProblemGroup() throws Exception {
    String broken = gml(node("RoadNode_1")).replace("</wfs:FeatureCollection>", "<wfs:member>");
    Runs.Run run =
        setup()
            .file(
                "links.gml",
                gml(link("RoadLink_1", "nodes.gml#RoadNode_1", "nodes.gml#RoadNode_2")))
            .file("nodes.gml", broken)
            .nodeEntries()
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.result().reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(run.result().limitations()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(run.count("notAssessable")).isEqualTo(1);
    assertThat(run.count("resolved")).isEqualTo(1);
    assertThat(run.codes()).containsExactly("XML_NOT_WELL_FORMED");
    assertThat(run.evidence())
        .contains("\"outcome\": \"INCOMPLETE\"")
        .contains("\"problem\": \"XML_NOT_WELL_FORMED\"")
        .contains("\"limitation\": \"FILE_NOT_ASSESSABLE\"");
  }

  @Test
  void aDefiniteFailureWinsOverAnUnreadFile() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", gml(link("RoadLink_1", "a.gml#RoadNode_9", "#RoadNode_9")))
            .file("b.gml", "not xml")
            .nodeEntries()
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.codes())
        .containsExactly("TARGET_NOT_FOUND", "TARGET_NOT_FOUND", "XML_NOT_WELL_FORMED");
    assertThat(run.evidence()).contains("\"outcome\": \"NOT_READ\"");
  }

  @Test
  void targetsAreMaskedUnlessTheyAreIdentifiers() throws Exception {
    List<String> planted =
        List.of(
            "https://data.example.org/tn?q=PLANTED_QUERY",
            "https://PLANTED_USER@data.example.org/tn",
            "https://data.example.org/PLANTED_LONG" + "x".repeat(263),
            "#PLANTED SPACE");
    Runs.Setup s = setup();
    String[] members = new String[planted.size()];
    for (int i = 0; i < planted.size(); i++) {
      members[i] = link("L" + i, planted.get(i), "#L" + i);
    }
    Runs.Run run =
        s.file("a.gml", gml(members))
            .entry(entry(NET, "startNode"))
            .parameter("\"internalUriPrefixes\": [\"https://\"]")
            .run(tmp);
    assertThat(run.outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.evidence()).doesNotContain("PLANTED").contains("\"target\": \"{value}\"");
    assertThat(planted.get(2)).hasSize(300);
  }

  @Test
  void aTargetWithSurroundingWhitespaceIsShownAsWritten() throws Exception {
    Runs.Run run =
        setup()
            .file("a.gml", gml(link("L1", " #RoadNode_9 ", "#L1")))
            .entry(entry(NET, "startNode"))
            .run(tmp);
    assertThat(string(member(run.occurrences(0).get(0), "target"))).isEqualTo(" #RoadNode_9 ");
  }

  @Test
  void manyDanglingReferencesFormOneGroupWithExactCountsAndCappedOccurrences() throws Exception {
    String[] members = new String[300];
    for (int i = 0; i < members.length; i++) {
      members[i] = link("L" + i, "#gone" + i, "#gone" + i);
    }
    Runs.Run run =
        setup()
            .file("a.gml", gml(members))
            .nodeEntries()
            .configuration("{\"maxOccurrencesPerGroup\": 5, \"maxErrorGroups\": 1}")
            .run(tmp);
    assertThat(run.codes()).containsExactly("TARGET_NOT_FOUND");
    assertThat(run.occurrences(0)).hasSize(5);
    assertThat(Runs.number(member(run.groups().get(0), "count"))).isEqualTo(300);
    assertThat(run.count("groupsOmitted")).isEqualTo(1);
    assertThat(run.count("unresolved")).isEqualTo(600);
    assertThat(run.evidence()).contains("\"truncated\": true");
  }

  @Test
  void theEvidenceIsIdenticalUnderOtherLocales() throws Exception {
    Runs.Setup s =
        setup()
            .file("links.gml", gml(link("RoadLink_1", "#RoadNode_1", "#RoadNode_9")))
            .file("nodes.gml", gml(node("RoadNode_1")))
            .nodeEntries()
            .parameter("\"fragmentScope\": \"snapshot\"");
    Locale before = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("en-US"));
      String us = s.run(tmp).evidence();
      Locale.setDefault(Locale.forLanguageTag("de-DE"));
      String de = s.run(tmp).evidence();
      assertThat(de).isEqualTo(us);
    } finally {
      Locale.setDefault(before);
    }
  }

  @Test
  void anInterruptedThreadStopsTheCheck() {
    Runs.Setup s = setup().file("a.gml", network()).nodeEntries();
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> s.run(tmp)).isInstanceOf(InterruptedException.class);
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void parametersOfAnotherShapeAreRejected() {
    assertThatThrownBy(() -> setup().file("a.gml", network()).run(tmp))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> setup().file("a.gml", network()).entry("1").run(tmp))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            setup()
                .file("a.gml", network())
                .entry(entry(NET, "element", "\"targetTypes\": []"))
                .run(tmp))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void messagesNameElementsWithPrefixesOfTheEvidence() {
    org.openfitnessframework.off.checks.inspire.tn.evidence.PathNamespaces namespaces =
        new org.openfitnessframework.off.checks.inspire.tn.evidence.PathNamespaces();
    javax.xml.namespace.QName p = new javax.xml.namespace.QName("urn:p", "prop");
    Message m =
        Message.of(
            org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionCode
                .TARGET_NOT_ASSESSABLE,
            p,
            p,
            List.of());
    assertThat(m.key()).startsWith("{urn:p}prop: ");
    assertThat(m.render(namespaces)).startsWith("ns:prop: target not found");
    assertThat(Message.text("x").render(namespaces)).isEqualTo("x");
    assertThat(namespaces.qualified("", "local")).isEqualTo("local");
    assertThat(namespaces.qualified("urn:q", "q")).isEqualTo("ns_2:q");
  }
}
