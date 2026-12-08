package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.CODELIST;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.TN;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.TN_RO;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.formOfWay;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.fow;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.gml;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.name;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.setup;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.core.model.ExecutionStatus;

/** AC-5 to AC-14 and the edge cases, run directly through a check context. */
class MeasurementTest {

  @TempDir Path tmp;

  private static final String FOW = CODELIST + "FormOfWayValue";
  private static final String SINGLE = FOW + "/singleCarriageway";
  private static final String DUAL = FOW + "/dualCarriageway";

  @Test
  void allValidCodesGiveOne() throws Exception {
    Measure.Run run =
        setup()
            .file("a.gml", gml(formOfWay("F1", fow(SINGLE)), formOfWay("F2", fow(DUAL))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.COMPLETED);
    assertThat(run.value()).isEqualTo("1");
    assertThat(run.detail("countedValues")).isEqualTo("2");
    assertThat(run.detail("validValues")).isEqualTo("2");
    assertThat(run.unit()).isEqualTo("http://qudt.org/vocab/unit/UNITLESS");
    assertThat(run.result().limitations()).isEmpty();
    assertThat(run.groups()).isEmpty();
  }

  @Test
  void theValueIsTruncatedToTwelveDecimals() {
    assertThat(CodelistConformance.ratio(987, 1000)).isEqualTo("0.987");
    assertThat(CodelistConformance.ratio(2, 3)).isEqualTo("0.666666666666");
    assertThat(CodelistConformance.ratio(3, 3)).isEqualTo("1");
    assertThat(CodelistConformance.ratio(0, 3)).isEqualTo("0");
    assertThat(CodelistConformance.ratio(999_999_999_999_999L, 1_000_000_000_000_000L))
        .isEqualTo("0.999999999999");
  }

  @Test
  void aMisspelledCodeAmongTenGivesPointNineAndOneUnmaskedGroup() throws Exception {
    List<String> members = new ArrayList<>();
    for (int i = 0; i < 9; i++) {
      members.add(formOfWay("F" + i, fow(SINGLE)));
    }
    members.add(formOfWay("F9", fow(FOW + "/singelCarriageway")));
    Measure.Run run =
        setup()
            .file("a.gml", gml(members.toArray(String[]::new)))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.value()).isEqualTo("0.9");
    assertThat(run.codes()).containsExactly("CODE_NOT_IN_CODELIST");
    assertThat(run.messages())
        .containsExactly(
            "'http://inspire.ec.europa.eu/codelist/FormOfWayValue/singelCarriageway' is not in"
                + " codelist 'http://inspire.ec.europa.eu/codelist/FormOfWayValue'");
    assertThat(run.paths()).containsExactly("tn-ro:FormOfWay[@gml:id='F9']/tn-ro:formOfWay");
    assertThat(run.evidence()).contains("\"line\": 12").contains("\"column\": 44");
  }

  @Test
  void codesAreComparedExactlyAndEachSpellingIsItsOwnGroup() throws Exception {
    Measure.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    formOfWay("A", fow(SINGLE.replace("http:", "https:"))),
                    formOfWay("B", fow(SINGLE + "/")),
                    formOfWay("C", fow(SINGLE.toUpperCase(java.util.Locale.ROOT))),
                    formOfWay("D", fow(SINGLE + "/")),
                    formOfWay("E", fow("  " + SINGLE + "\n\t"))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.detail("countedValues")).isEqualTo("5");
    assertThat(run.detail("validValues")).isEqualTo("1");
    assertThat(run.codes()).containsOnly("CODE_NOT_IN_CODELIST").hasSize(3);
    assertThat(Measure.number(Measure.member(run.groups().get(1), "count"))).isEqualTo(2);
  }

  @Test
  void aPropertyWithoutHrefThatIsNotVoidIsNotAReference() throws Exception {
    Measure.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    formOfWay("A", "<tn-ro:formOfWay>singleCarriageway</tn-ro:formOfWay>"),
                    formOfWay("B", "<tn-ro:formOfWay nilReason=\"unknown\">text</tn-ro:formOfWay>"),
                    formOfWay("C", "<tn-ro:formOfWay nilReason=\"unknown\"><x/></tn-ro:formOfWay>"),
                    formOfWay("D", fow(SINGLE))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.value()).isEqualTo("0.25");
    assertThat(run.codes()).containsExactly("CODE_NOT_A_REFERENCE");
    assertThat(run.bindingCount(0, "notAReference")).isEqualTo(3);
    assertThat(run.evidence()).doesNotContain("singleCarriageway<").doesNotContain("text");
  }

  @Test
  void voidValuesCountByVoidValuesAndAreAlwaysReported() throws Exception {
    String data =
        gml(
            formOfWay("A", fow(SINGLE)),
            formOfWay("B", "<tn-ro:formOfWay xsi:nil=\"true\" nilReason=\"unknown\"/>"),
            formOfWay("C", "<tn-ro:formOfWay nilReason=\"withheld\">  </tn-ro:formOfWay>"),
            formOfWay("D", "<tn-ro:formOfWay xsi:nil=\"1\"/>"));
    Measure.Run excluded =
        setup().file("a.gml", data).bindTn(TN_RO, "formOfWay", "FormOfWayValue").run(tmp);
    assertThat(excluded.value()).isEqualTo("1");
    assertThat(excluded.detail("countedValues")).isEqualTo("1");
    assertThat(excluded.codes()).containsOnly("CODE_VOID");
    assertThat(excluded.messages())
        .containsExactly(
            "The value is void with nilReason 'unknown'",
            "The value is void with nilReason 'withheld'",
            "The value is void without nilReason");
    assertThat(excluded.evidence()).contains("\"voidValues\": \"excluded\"");

    Measure.Run invalid =
        setup()
            .file("a.gml", data)
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue", "\"voidValues\": \"invalid\"")
            .run(tmp);
    assertThat(invalid.value()).isEqualTo("0.25");
    assertThat(invalid.bindingCount(0, "void")).isEqualTo(3);

    Measure.Run valid =
        setup()
            .file("a.gml", data)
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue", "\"voidValues\": \"valid\"")
            .run(tmp);
    assertThat(valid.value()).isEqualTo("1");
    assertThat(valid.detail("countedValues")).isEqualTo("4");
  }

  @Test
  void anHrefWinsOverNilReasonAndXsiNil() throws Exception {
    Measure.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    formOfWay(
                        "A", "<tn-ro:formOfWay xlink:href=\"" + SINGLE + "\" nilReason=\"x\"/>"),
                    formOfWay(
                        "B", "<tn-ro:formOfWay xlink:href=\"" + DUAL + "\" xsi:nil=\"true\"/>")))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.value()).isEqualTo("1");
    assertThat(run.groups()).isEmpty();
    assertThat(run.bindingCount(0, "void")).isZero();
  }

  @Test
  void nilReasonsOutsideTheStandardOnesAndPlainUrisAreMasked() throws Exception {
    Measure.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    formOfWay("A", "<tn-ro:formOfWay nilReason=\"other:secret-reason\"/>"),
                    formOfWay("B", "<tn-ro:formOfWay nilReason=\"http://example.org/why\"/>"),
                    formOfWay("C", "<tn-ro:formOfWay nilReason=\"missing\"/>"),
                    formOfWay("D", "<tn-ro:formOfWay nilReason=\"inapplicable\"/>"),
                    formOfWay("E", "<tn-ro:formOfWay nilReason=\"template\"/>")))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.messages())
        .containsExactly(
            "The value is void with nilReason '{value}'",
            "The value is void with nilReason 'http://example.org/why'",
            "The value is void with nilReason 'missing'",
            "The value is void with nilReason 'inapplicable'",
            "The value is void with nilReason 'template'");
    assertThat(run.evidence()).doesNotContain("secret-reason");
    assertThat(run.status()).isEqualTo(ExecutionStatus.INAPPLICABLE);
  }

  @Test
  void elementsWithoutThePropertyAreNotCounted() throws Exception {
    Measure.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    "<tn-ro:FormOfWay gml:id=\"A\"/>",
                    formOfWay("B", "<tn-ro:other xlink:href=\"x\"/>")))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.INAPPLICABLE);
    assertThat(run.value()).isNull();
    assertThat(run.result().limitations()).isEmpty();
    assertThat(run.detail("countedValues")).isEqualTo("0");
    assertThat(run.count("boundProperties")).isZero();
  }

  @Test
  void featureTypesBindOnlyDirectChildrenOfThoseObjects() throws Exception {
    String direction = CODELIST + "LinkDirectionValue/";
    String data =
        gml(
            "<tn:TrafficFlowDirection gml:id=\"T1\"><tn:direction xlink:href=\""
                + direction
                + "bothDirections\"/></tn:TrafficFlowDirection>",
            "<tn:TrafficFlowDirection gml:id=\"T2\"><x><tn:direction xlink:href=\"nested\"/></x>"
                + "</tn:TrafficFlowDirection>",
            "<tn:Other gml:id=\"O1\"><tn:direction xlink:href=\"other\"/></tn:Other>",
            "<tn:TrafficFlowDirection><tn:direction xlink:href=\"noid\"/></tn:TrafficFlowDirection>");
    Measure.Run run =
        setup()
            .file("a.gml", data)
            .bindTn(
                TN,
                "direction",
                "LinkDirectionValue",
                "\"featureTypes\": [" + name(TN, "TrafficFlowDirection") + "]")
            .run(tmp);
    assertThat(run.value()).isEqualTo("1");
    assertThat(run.count("boundProperties")).isEqualTo(1);

    Measure.Run all =
        setup().file("a.gml", data).bindTn(TN, "direction", "LinkDirectionValue").run(tmp);
    assertThat(all.count("boundProperties")).isEqualTo(4);
    assertThat(all.value()).isEqualTo("0.25");
  }

  @Test
  void bindingsWithDisjointFeatureTypesEachCountTheirProperties() throws Exception {
    String data =
        gml(
            "<tn:TrafficFlowDirection gml:id=\"T1\"><tn:direction xlink:href=\""
                + CODELIST
                + "LinkDirectionValue/inDirection\"/></tn:TrafficFlowDirection>",
            "<tn-ro:SpeedLimit gml:id=\"S1\"><tn:direction xlink:href=\""
                + CODELIST
                + "LinkDirectionValue/nowhere\"/></tn-ro:SpeedLimit>");
    Measure.Setup s = setup().file("a.gml", data);
    String ref = s.codelist("LinkDirectionValue", Measure.tnCodelist("LinkDirectionValue"));
    s.bind(TN, "direction", ref, "\"featureTypes\": [" + name(TN, "TrafficFlowDirection") + "]");
    s.bind(TN, "direction", ref, "\"featureTypes\": [" + name(TN_RO, "SpeedLimit") + "]");
    Measure.Run run = s.run(tmp);
    assertThat(run.value()).isEqualTo("0.5");
    assertThat(run.bindingCount(0, "validValues")).isEqualTo(1);
    assertThat(run.bindingCount(1, "invalidValues")).isEqualTo(1);
    assertThat(run.count("countedValues")).isEqualTo(2);
  }

  @Test
  void overlappingBindingsAreAnErrorBeforeAnythingIsRead() throws Exception {
    Measure.Setup both = setup().file("a.gml", gml(formOfWay("A", fow(SINGLE))));
    String ref = both.codelist("FormOfWayValue", Measure.tnCodelist("FormOfWayValue"));
    both.bind(TN_RO, "formOfWay", ref).bind(TN_RO, "formOfWay", ref);
    Measure.Run run = both.run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.ERROR);
    assertThat(run.value()).isNull();
    assertThat(run.result().limitations()).containsExactly("CHECK_PARAMETERS_INVALID");
    assertThat(run.evidence())
        .contains("\"limitation\": \"CHECK_PARAMETERS_INVALID\"")
        .contains("\"bindings\": [\n      0,\n      1\n    ]");

    Measure.Setup shared = setup().file("a.gml", gml(formOfWay("A", fow(SINGLE))));
    String r = shared.codelist("FormOfWayValue", Measure.tnCodelist("FormOfWayValue"));
    shared.bind(TN_RO, "formOfWay", r, "\"featureTypes\": [" + name(TN_RO, "FormOfWay") + "]");
    shared.bind(
        TN_RO,
        "formOfWay",
        r,
        "\"featureTypes\": [" + name(TN_RO, "X") + ", " + name(TN_RO, "FormOfWay") + "]");
    assertThat(shared.run(tmp).result().limitations()).containsExactly("CHECK_PARAMETERS_INVALID");

    Measure.Setup oneWithout = setup().file("a.gml", gml(formOfWay("A", fow(SINGLE))));
    String o = oneWithout.codelist("FormOfWayValue", Measure.tnCodelist("FormOfWayValue"));
    oneWithout.bind(TN_RO, "formOfWay", o);
    oneWithout.bind(TN_RO, "formOfWay", o, "\"featureTypes\": [" + name(TN_RO, "FormOfWay") + "]");
    assertThat(oneWithout.run(tmp).result().limitations())
        .containsExactly("CHECK_PARAMETERS_INVALID");
  }

  @Test
  void retiredAndSupersededCodesAreInvalidAndGroupedSeparately() throws Exception {
    byte[] list =
        Measure.snapshot(
            "urn:x:list",
            "none",
            "urn:x:list:a",
            "valid",
            "urn:x:list:r",
            "retired",
            "urn:x:list:s",
            "superseded",
            "urn:x:list:i",
            "invalid",
            "urn:x:list:q",
            "submitted");
    Measure.Setup s =
        setup()
            .file(
                "a.gml",
                gml(
                    formOfWay("A", fow("urn:x:list:a")),
                    formOfWay("R", fow("urn:x:list:r")),
                    formOfWay("S", fow("urn:x:list:s")),
                    formOfWay("I", fow("urn:x:list:i")),
                    formOfWay("Q", fow("urn:x:list:q"))));
    s.bind(TN_RO, "formOfWay", s.codelist("list", list));
    Measure.Run run = s.run(tmp);
    assertThat(run.value()).isEqualTo("0.2");
    assertThat(run.codes())
        .containsExactly(
            "CODE_RETIRED", "CODE_SUPERSEDED", "CODE_NOT_IN_CODELIST", "CODE_NOT_IN_CODELIST");
    assertThat(run.messages().get(0))
        .isEqualTo("'urn:x:list:r' is retired in codelist 'urn:x:list'");
    assertThat(run.messages().get(1))
        .isEqualTo("'urn:x:list:s' is superseded in codelist 'urn:x:list'");
    assertThat(run.bindingCount(0, "retiredOrSuperseded")).isEqualTo(2);
  }

  @Test
  void codesOutsideAnExtensibleListCountByExtensionValues() throws Exception {
    for (String ext : List.of("open", "any", "narrower")) {
      byte[] list = Measure.snapshot("urn:x:list", ext, "urn:x:list:a", "valid");
      String data = gml(formOfWay("A", fow("urn:x:list:a")), formOfWay("B", fow("urn:x:other:b")));
      Measure.Setup def = setup().file("a.gml", data);
      def.bind(TN_RO, "formOfWay", def.codelist("list", list));
      Measure.Run d = def.run(tmp);
      assertThat(d.value()).isEqualTo("0.5");
      assertThat(d.codes()).containsExactly("CODE_EXTENSION");
      assertThat(d.messages())
          .containsExactly(
              "'urn:x:other:b' is not in codelist 'urn:x:list', whose extensibility is '"
                  + ext
                  + "'");
      assertThat(d.evidence()).contains("\"extensionValues\": \"invalid\"");

      Measure.Setup valid = setup().file("a.gml", data);
      valid.bind(
          TN_RO, "formOfWay", valid.codelist("list", list), "\"extensionValues\": \"valid\"");
      assertThat(valid.run(tmp).value()).isEqualTo("1");

      Measure.Setup excluded = setup().file("a.gml", data);
      excluded.bind(
          TN_RO, "formOfWay", excluded.codelist("list", list), "\"extensionValues\": \"excluded\"");
      Measure.Run e = excluded.run(tmp);
      assertThat(e.value()).isEqualTo("1");
      assertThat(e.detail("countedValues")).isEqualTo("1");
      assertThat(e.codes()).containsExactly("CODE_EXTENSION");
    }
  }

  @Test
  void anEmptyListMakesEveryCodeNotInItOrAnExtension() throws Exception {
    Measure.Setup none = setup().file("a.gml", gml(formOfWay("A", fow("urn:x:a"))));
    none.bind(TN_RO, "formOfWay", none.codelist("e", Measure.snapshot("urn:x", "none")));
    assertThat(none.run(tmp).codes()).containsExactly("CODE_NOT_IN_CODELIST");
    Measure.Setup open = setup().file("a.gml", gml(formOfWay("A", fow("urn:x:a"))));
    open.bind(TN_RO, "formOfWay", open.codelist("e", Measure.snapshot("urn:x", "open")));
    assertThat(open.run(tmp).codes()).containsExactly("CODE_EXTENSION");
  }

  @Test
  void aCodeFromAnotherListIsNotInCodelist() throws Exception {
    Measure.Run run =
        setup()
            .file("a.gml", gml(formOfWay("A", fow(CODELIST + "RoadSurfaceCategoryValue/paved"))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.value()).isEqualTo("0");
    assertThat(run.codes()).containsExactly("CODE_NOT_IN_CODELIST");
  }

  @Test
  void anUnavailableSnapshotIsAnErrorWithTheBindingInTheEvidence() throws Exception {
    Measure.Setup s = setup().file("a.gml", gml(formOfWay("A", fow(SINGLE))));
    s.bindTn(TN_RO, "formOfWay", "FormOfWayValue");
    s.bind(TN_RO, "formOfRoadNode", Measure.refJson("urn:missing", new byte[] {7}));
    Measure.Run run = s.run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.ERROR);
    assertThat(run.result().limitations()).containsExactly("CODELIST_UNAVAILABLE");
    assertThat(run.detail("countedValues")).isEqualTo("0");
    assertThat(run.evidence())
        .contains("\"code\": \"CODELIST_UNAVAILABLE\"")
        .contains("\"codelistId\": \"http://inspire.ec.europa.eu/codelist/FormOfWayValue\"")
        .contains("\"files\": []");
  }

  @Test
  void anInvalidSnapshotIsAnErrorWithADetail() throws Exception {
    Measure.Setup s = setup().file("a.gml", gml(formOfWay("A", fow(SINGLE))));
    s.bind(
        TN_RO,
        "formOfWay",
        s.codelist("bad", "{\"codelist\": {}}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    Measure.Run run = s.run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.ERROR);
    assertThat(run.result().limitations()).containsExactly("CODELIST_INVALID");
    assertThat(run.evidence()).contains("\"detail\": \"CODELIST_ID_MISSING\"");
  }

  @Test
  void anInvalidCheckConfigurationIsAnError() throws Exception {
    Measure.Run run =
        setup()
            .file("a.gml", gml(formOfWay("A", fow(SINGLE))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .configuration("{\"maxErrorGroups\": 0}")
            .run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.ERROR);
    assertThat(run.result().limitations()).containsExactly("CHECK_CONFIGURATION_INVALID");
    assertThat(run.evidence()).contains("\"member\": \"maxErrorGroups\"");
  }

  @Test
  void aFileNotReadCompletelyIsInconclusiveAndNotGml32IsOnlyCounted() throws Exception {
    Measure.Run run =
        setup()
            .file("a.gml", gml(formOfWay("A", fow(SINGLE))))
            .file("b.gml", gml(formOfWay("B", fow(SINGLE))).replace("</wfs:FeatureCollection>", ""))
            .file("c.xml", "<metadata><tn-ro:formOfWay xmlns:tn-ro=\"" + TN_RO + "\"/></metadata>")
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.INCONCLUSIVE);
    assertThat(run.value()).isNull();
    assertThat(run.result().limitations()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(run.count("incomplete")).isEqualTo(1);
    assertThat(run.count("notGml32")).isEqualTo(1);
    assertThat(run.count("boundProperties")).isEqualTo(2);
    assertThat(run.codes()).containsExactly("XML_NOT_WELL_FORMED");
    assertThat(run.evidence())
        .contains("\"limitation\": \"FILE_NOT_ASSESSABLE\"")
        .contains("\"outcome\": \"NOT_GML_32\"");

    Measure.Run withMetadata =
        setup()
            .file("a.gml", gml(formOfWay("A", fow(SINGLE))))
            .file("c.xml", "<metadata><tn-ro:formOfWay xmlns:tn-ro=\"" + TN_RO + "\"/></metadata>")
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(withMetadata.status()).isEqualTo(ExecutionStatus.COMPLETED);
    assertThat(withMetadata.value()).isEqualTo("1");
  }

  @Test
  void aFileThatCannotBeReadIsInconclusive() throws Exception {
    Measure.Run run =
        setup()
            .file("a.gml", "<!DOCTYPE x []><x/>")
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(run.status()).isEqualTo(ExecutionStatus.INCONCLUSIVE);
    assertThat(run.count("notRead")).isEqualTo(1);
    assertThat(run.codes()).containsExactly("DTD_NOT_ALLOWED");
  }

  @Test
  void manyDistinctCodesAreCappedAndCountedInGroupsOmitted() throws Exception {
    List<String> members = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      members.add(formOfWay("F" + i, fow(FOW + "/wrong" + i)));
      members.add(formOfWay("G" + i, fow(FOW + "/wrong" + i)));
    }
    Measure.Run run =
        setup()
            .file("a.gml", gml(members.toArray(String[]::new)))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .configuration("{\"maxErrorGroups\": 10, \"maxOccurrencesPerGroup\": 1}")
            .run(tmp);
    assertThat(run.groups()).hasSize(10);
    assertThat(run.count("groupsOmitted")).isEqualTo(40);
    assertThat(run.evidence()).contains("\"truncated\": true").contains("\"count\": 2");
    assertThat(run.paths()).hasSize(10);
    assertThat(run.detail("countedValues")).isEqualTo("100");
  }

  @Test
  void anInterruptStopsReadingWithInterruptedException() {
    Measure.Setup s =
        setup()
            .file("a.gml", gml(formOfWay("A", fow(SINGLE))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue");
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> s.run(tmp)).isInstanceOf(InterruptedException.class);
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void parametersOfAnotherShapeAreAProgrammingError() {
    assertThatThrownBy(() -> Bindings.read(Measure.json("{}")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Bindings.read(Measure.json("{\"bindings\": [1]}")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Bindings.read(Measure.json("{\"bindings\": [{\"property\": 1}]}")))
        .isInstanceOf(IllegalArgumentException.class);
    String property = "\"property\": " + name("u", "p");
    assertThatThrownBy(() -> Bindings.read(Measure.json("{\"bindings\": [{" + property + "}]}")))
        .isInstanceOf(IllegalArgumentException.class);
    String codelist = "\"codelist\": " + Measure.refJson("urn:x", new byte[] {1});
    assertThatThrownBy(() ->
            Bindings.read(
                Measure.json("{\"bindings\": [{" + property + ", \"codelist\": {\"id\": 1}}]}")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            Bindings.read(
                Measure.json(
                    "{\"bindings\": [{"
                        + property
                        + ", "
                        + codelist
                        + ", \"voidValues\": \"maybe\"}]}")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            Bindings.read(
                Measure.json(
                    "{\"bindings\": [{"
                        + property
                        + ", "
                        + codelist
                        + ", \"featureTypes\": []}]}")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            Bindings.read(Measure.json("{\"bindings\": [{" + property + ", " + codelist + "}]}")))
        .singleElement()
        .satisfies(b -> {
          assertThat(b.extensionValues()).isEqualTo(Counting.INVALID);
          assertThat(b.voidValues()).isEqualTo(Counting.EXCLUDED);
          assertThat(b.featureTypes()).isNull();
        });
  }
}
