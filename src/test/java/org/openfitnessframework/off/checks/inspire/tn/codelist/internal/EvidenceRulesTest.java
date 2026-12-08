package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.CODELIST;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.TN_RO;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.formOfWay;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.fow;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.gml;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.name;
import static org.openfitnessframework.off.checks.inspire.tn.codelist.internal.Measure.setup;

import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-15 to AC-19: the evidence file. */
class EvidenceRulesTest {

  @TempDir Path tmp;

  private static final String FOW = CODELIST + "FormOfWayValue/";

  private static Measure.Setup sample() {
    return setup()
        .file(
            "b/links.gml",
            gml(
                formOfWay("F1", fow(FOW + "singleCarriageway")),
                formOfWay("F2", fow(FOW + "wrong")),
                formOfWay("F3", "<tn-ro:formOfWay nilReason=\"unknown\"/>"),
                "<tn-ro:RoadNode gml:id=\"N1\"><tn-ro:formOfRoadNode xlink:href=\""
                    + CODELIST
                    + "FormOfRoadNodeValue/junction\"/></tn-ro:RoadNode>"))
        .file("a/more.gml", gml(formOfWay("F4", fow(FOW + "wrong"))))
        .bindTn(
            TN_RO,
            "formOfWay",
            "FormOfWayValue",
            "\"featureTypes\": [" + name(TN_RO, "FormOfWay") + "]")
        .bindTn(TN_RO, "formOfRoadNode", "FormOfRoadNodeValue", "\"voidValues\": \"invalid\"");
  }

  @Test
  void theEvidenceHasBindingsCountsFilesNamespacesAndGroups() throws Exception {
    Measure.Run run = sample().run(tmp);
    assertThat(run.value()).isEqualTo("0.5");
    String e = run.evidence();
    assertThat(e)
        .startsWith(
            """
            {
              "definition": "https://open-fitness-framework.org/defs/codelist-conformance/1.0",
              "checkConfiguration": {
                "maxErrorGroups": 100,
                "maxOccurrencesPerGroup": 100
              },
              "bindings": [\
            """)
        .contains("\"localName\": \"formOfWay\"")
        .contains("\"featureTypes\": [")
        .contains("\"id\": \"https://example.org/artifacts/codelists/FormOfWayValue\"")
        .contains("\"codelistId\": \"http://inspire.ec.europa.eu/codelist/FormOfRoadNodeValue\"")
        .contains("\"extensibility\": \"none\"")
        .contains("\"voidValues\": \"invalid\"")
        .endsWith("]\n}\n");
    assertThat(
            ((org.openfitnessframework.off.core.json.JsonObject)
                    Measure.member(run.json(), "namespaces"))
                .members())
        .containsExactly(
            java.util.Map.entry(
                "gml", new org.openfitnessframework.off.core.json.JsonString(Measure.GML)),
            java.util.Map.entry(
                "tn-ro", new org.openfitnessframework.off.core.json.JsonString(TN_RO)));
    assertThat(run.bindingCount(0, "boundProperties")).isEqualTo(4);
    assertThat(run.bindingCount(0, "countedValues")).isEqualTo(3);
    assertThat(run.bindingCount(0, "validValues")).isEqualTo(1);
    assertThat(run.bindingCount(0, "invalidValues")).isEqualTo(2);
    assertThat(run.bindingCount(0, "notInCodelist")).isEqualTo(2);
    assertThat(run.bindingCount(0, "void")).isEqualTo(1);
    assertThat(run.bindingCount(1, "validValues")).isEqualTo(1);
    assertThat(run.count("files")).isEqualTo(2);
    assertThat(run.count("read")).isEqualTo(2);
    assertThat(run.count("countedValues")).isEqualTo(4);
    assertThat(run.count("validValues")).isEqualTo(2);
    assertThat(run.codes()).containsExactly("CODE_NOT_IN_CODELIST", "CODE_VOID");
    assertThat(run.paths())
        .containsExactly(
            "tn-ro:FormOfWay[@gml:id='F4']/tn-ro:formOfWay",
            "tn-ro:FormOfWay[@gml:id='F2']/tn-ro:formOfWay",
            "tn-ro:FormOfWay[@gml:id='F3']/tn-ro:formOfWay");
    assertThat(e).contains("\"files\": 2,\n      \"occurrences\"");
    assertThat(e.indexOf("\"file\": \"a/more.gml\""))
        .isLessThan(e.indexOf("\"file\": \"b/links.gml\""));
  }

  @Test
  void offendingValuesThatAreNotPlainUrisNeverReachTheEvidence() throws Exception {
    String query = "http://e.org/plantedQuery?secret=planted1";
    String userInfo = "http://planteduser:pw@e.org/planted2";
    String long300 = "http://e.org/planted3" + "x".repeat(279);
    String text = "plantedText4";
    Measure.Run run =
        setup()
            .file(
                "a.gml",
                gml(
                    formOfWay("A", fow(query)),
                    formOfWay("B", fow(userInfo)),
                    formOfWay("C", fow(long300)),
                    formOfWay("D", "<tn-ro:formOfWay>" + text + "</tn-ro:formOfWay>"),
                    formOfWay("E", fow(text))))
            .bindTn(TN_RO, "formOfWay", "FormOfWayValue")
            .run(tmp);
    assertThat(long300).hasSize(300);
    assertThat(run.evidence())
        .doesNotContain("planted")
        .contains(
            "'{value}' is not in codelist 'http://inspire.ec.europa.eu/codelist/FormOfWayValue'");
    assertThat(run.codes()).containsExactly("CODE_NOT_IN_CODELIST", "CODE_NOT_A_REFERENCE");
    assertThat(run.count("groups")).isEqualTo(2);
  }

  @Test
  void theSameInputGivesTheSameBytesUnderEveryLocale() throws Exception {
    Locale before = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("en-US"));
      String us = sample().run(tmp).evidence();
      Locale.setDefault(Locale.forLanguageTag("de-DE"));
      String de = sample().run(tmp).evidence();
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      String tr = sample().run(tmp).evidence();
      assertThat(de).isEqualTo(us);
      assertThat(tr).isEqualTo(us);
    } finally {
      Locale.setDefault(before);
    }
  }
}
