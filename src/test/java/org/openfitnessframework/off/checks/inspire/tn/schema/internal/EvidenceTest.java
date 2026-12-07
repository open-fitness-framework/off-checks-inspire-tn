package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.engine.spi.CheckResult;

/** AC-14 to AC-20, EC-7, EC-8: the evidence file. */
class EvidenceTest {

  @TempDir Path tmp;

  private static String badCount(String id) {
    return TestBundles.feature(id, "<t:count>nope</t:count>");
  }

  private static Runs.Run withConfiguration(Path tmp, Map<String, String> files, String config)
      throws Exception {
    return Runs.files(tmp, files, TestBundles.standardZip(), config, TestBundles.ENTRY);
  }

  private static List<JsonObject> occurrences(JsonObject group) {
    return ((JsonArray) Runs.member(group, "occurrences"))
        .elements().stream().map(v -> (JsonObject) v).toList();
  }

  @Test
  void theEvidenceHasItsMembersInAFixedOrder() throws Exception {
    Runs.Run run =
        Runs.standard(
            tmp,
            Map.of(
                "a.xml",
                TestBundles.collection(badCount("F1")),
                "b.xml",
                "<t:Collection xmlns:t=\"http://example.org/t\"/>"));
    JsonObject json = run.json();
    assertThat(json.members().keySet())
        .containsExactly(
            "definition",
            "schema",
            "entrySchemas",
            "checkConfiguration",
            "counts",
            "files",
            "namespaces",
            "groups");
    assertThat(Runs.string(Runs.member(json, "definition")))
        .isEqualTo("https://open-fitness-framework.org/defs/xml-schema-conformity/1.0");
    assertThat(Runs.string(Runs.member(json, "schema", "id"))).isEqualTo(Runs.BUNDLE_ID);
    assertThat(((JsonObject) Runs.member(json, "counts")).members().keySet())
        .containsExactly(
            "files",
            "valid",
            "invalid",
            "notAssessable",
            "errors",
            "warnings",
            "groups",
            "groupsOmitted",
            "truncated");
    JsonObject line = (JsonObject) ((JsonArray) Runs.member(json, "files")).elements().get(0);
    assertThat(line.members().keySet()).containsExactly("file", "outcome", "errors", "warnings");
    assertThat(Runs.string(Runs.member(json, "namespaces", "t"))).isEqualTo(TestBundles.T);
    JsonObject group = run.groups().get(0);
    assertThat(group.members().keySet())
        .containsExactly("constraint", "message", "count", "files", "occurrences");
    assertThat(occurrences(group).get(0).members().keySet())
        .containsExactly("file", "line", "column", "path");
    assertThat(run.count("groups")).isEqualTo(2);
    assertThat(run.count("groupsOmitted")).isZero();
    assertThat(Runs.member(json, "counts", "truncated").toString())
        .isEqualTo("JsonBoolean[value=false]");
  }

  @Test
  void identicalErrorsAcrossFilesFormOneGroupInTheOrderOfTheirFirstOccurrence() throws Exception {
    Map<String, String> files = new LinkedHashMap<>();
    // b.xml is listed first, but files are taken in path order
    files.put("b.xml", TestBundles.collection(badCount("B1")));
    files.put(
        "a.xml",
        TestBundles.collection(
            TestBundles.feature("A1", "<t:kind>other</t:kind>"), badCount("A2"), badCount("A3")));
    Runs.Run run = Runs.standard(tmp, files);
    assertThat(run.constraints())
        .containsExactly(
            "cvc-enumeration-valid",
            "cvc-type.3.1.3",
            "cvc-datatype-valid.1.2.1",
            "cvc-type.3.1.3");
    JsonObject datatype = run.groups().get(2);
    assertThat(Runs.number(Runs.member(datatype, "count"))).isEqualTo(3);
    assertThat(Runs.number(Runs.member(datatype, "files"))).isEqualTo(2);
    assertThat(occurrences(datatype).stream().map(o -> Runs.string(Runs.member(o, "file"))))
        .containsExactly("a.xml", "a.xml", "b.xml");
    assertThat(occurrences(datatype).stream().map(o -> Runs.string(Runs.member(o, "path"))))
        .containsExactly(
            "t:Feature[@gml:id='A2']/t:count",
            "t:Feature[@gml:id='A3']/t:count",
            "t:Feature[@gml:id='B1']/t:count");
    assertThat(Runs.number(Runs.member(occurrences(datatype).get(1), "line"))).isEqualTo(5);
  }

  @Test
  void plantedDataValuesNeverReachTheEvidence() throws Exception {
    String doc =
        TestBundles.collection(
            TestBundles.feature(
                "F1",
                "<t:code>Qxv7PlantedCode</t:code><t:kind>Qxv7PlantedKind</t:kind>"
                    + "<t:count>Qxv7PlantedCount</t:count>"
                    + "<t:part size=\"Qxv7PlantedSize\"><t:value>Qxv7PlantedValue</t:value></t:part>"),
            "<t:Feature gml:id=\"9Qxv7PlantedId\"><t:required>x</t:required></t:Feature>",
            TestBundles.feature("F2"),
            TestBundles.feature("F2"),
            "<t:Feature gml:id=\"F3\">Qxv7PlantedMixed<t:required>x</t:required></t:Feature>");
    Runs.Run run = Runs.standard(tmp, doc);
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.evidence()).doesNotContain("Qxv7");
    assertThat(run.evidence()).contains("{value}");
    // values that come from the schema are kept
    assertThat(run.evidence()).contains("[A-Z]{3}").contains("[alpha, beta]");
    assertThat(run.constraints())
        .contains(
            "cvc-pattern-valid",
            "cvc-enumeration-valid",
            "cvc-datatype-valid.1.2.1",
            "cvc-attribute.3",
            "cvc-id.2",
            "cvc-complex-type.2.3");
  }

  @Test
  void theEvidenceBytesDoNotDependOnTheDefaultLocale() throws Exception {
    Locale saved = Locale.getDefault();
    String doc =
        TestBundles.collection(
            badCount("F1"),
            "<t:Feature gml:id=\"F2\"/>",
            "<t:Feature gml:id=\"F3\"><t:odd/></t:Feature>");
    try {
      Locale.setDefault(Locale.forLanguageTag("de-DE"));
      String german = Runs.standard(tmp, doc).evidence();
      Locale.setDefault(Locale.forLanguageTag("en-US"));
      String english = Runs.standard(tmp, doc).evidence();
      assertThat(german).isEqualTo(english);
      assertThat(german)
          .contains("is not a valid value for 'integer'")
          .contains("is not complete")
          .doesNotContain("Ungültig")
          .doesNotContain("nicht");
    } finally {
      Locale.setDefault(saved);
    }
  }

  @Test
  void pathsAnchorAtTheNearestValidGmlIdAndStayStable() throws Exception {
    String one =
        TestBundles.collection(
            TestBundles.feature("F1"),
            TestBundles.feature(
                "F2", "<t:part><t:value>1</t:value><t:value>bad</t:value></t:part><t:part/>"));
    String reordered =
        TestBundles.collection(
                TestBundles.feature("F0"),
                TestBundles.feature(
                    "F2",
                    "\n\n  <t:part>\n<t:value>1</t:value>\n   <t:value>bad</t:value></t:part>"
                        + "<t:part/>"),
                TestBundles.feature("F1"),
                TestBundles.feature("F9"))
            .replace("<t:member>", "\n<t:member>\n");
    Runs.Run a = Runs.standard(tmp, one);
    Runs.Run b = Runs.standard(tmp, reordered);
    assertThat(a.paths())
        .containsExactly(
            "t:Feature[@gml:id='F2']/t:part[1]/t:value[2]",
            "t:Feature[@gml:id='F2']/t:part[1]/t:value[2]");
    assertThat(b.paths()).isEqualTo(a.paths());
    assertThat(b.groups().get(0).members().get("message"))
        .isEqualTo(a.groups().get(0).members().get("message"));
  }

  @Test
  void withoutAnAnchorThePathIsPositionalFromTheRootWithTheDocumentsPrefixes() throws Exception {
    String doc =
        "<x:Collection xmlns:x=\"http://example.org/t\" xmlns:g=\"http://www.opengis.net/gml/3.2\">"
            + "<x:member><x:Feature g:id=\"F1\"><x:required>x</x:required></x:Feature></x:member>"
            + "<x:member/>"
            + "<x:member><x:Feature><x:required>x</x:required></x:Feature></x:member>"
            + "</x:Collection>";
    Runs.Run run = Runs.standard(tmp, doc);
    assertThat(run.constraints()).containsExactly("cvc-complex-type.2.4.b", "cvc-complex-type.4");
    assertThat(run.paths())
        .containsExactly("/x:Collection/x:member[2]", "/x:Collection/x:member[3]/x:Feature");
    assertThat(Runs.string(Runs.member(run.json(), "namespaces", "x"))).isEqualTo(TestBundles.T);
    assertThat(((JsonObject) Runs.member(run.json(), "namespaces")).members()).hasSize(1);
  }

  @Test
  void theCapsLimitGroupsAndOccurrencesButTotalsStayExact() throws Exception {
    String doc =
        TestBundles.collection(
            badCount("F1"),
            badCount("F2"),
            badCount("F3"),
            TestBundles.feature("F4", "<t:kind>x</t:kind>"));
    Runs.Run run =
        withConfiguration(
            tmp, Map.of("a.xml", doc), "{\"maxOccurrencesPerGroup\":2,\"maxErrorGroups\":2}");
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(Runs.number(Runs.member(run.json(), "checkConfiguration", "maxErrorGroups")))
        .isEqualTo(2);
    assertThat(run.constraints()).containsExactly("cvc-datatype-valid.1.2.1", "cvc-type.3.1.3");
    assertThat(run.count("errors")).isEqualTo(8);
    assertThat(run.count("groups")).isEqualTo(2);
    assertThat(run.count("groupsOmitted")).isEqualTo(2);
    assertThat(Runs.member(run.json(), "counts", "truncated").toString())
        .isEqualTo("JsonBoolean[value=true]");
    assertThat(Runs.number(Runs.member(run.groups().get(0), "count"))).isEqualTo(3);
    assertThat(occurrences(run.groups().get(0))).hasSize(2);
  }

  @Test
  void onlyOccurrencesOverTheCapAlsoTruncate() throws Exception {
    Runs.Run run =
        withConfiguration(
            tmp,
            Map.of("a.xml", TestBundles.collection(badCount("F1"), badCount("F2"))),
            "{\"maxOccurrencesPerGroup\":1}");
    assertThat(run.count("groupsOmitted")).isZero();
    assertThat(Runs.member(run.json(), "counts", "truncated").toString())
        .isEqualTo("JsonBoolean[value=true]");
  }

  @Test
  void theBoundsOfTheCapsAreAllowed() throws Exception {
    Runs.Run run =
        withConfiguration(
            tmp,
            Map.of("a.xml", TestBundles.collection(TestBundles.feature("F1"))),
            "{\"maxErrorGroups\":1,\"maxOccurrencesPerGroup\":10000}");
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"other\":1}",
        "{\"maxErrorGroups\":0}",
        "{\"maxErrorGroups\":10001}",
        "{\"maxErrorGroups\":\"5\"}",
        "{\"maxErrorGroups\":1.5}",
        "{\"maxErrorGroups\":-3}",
        "{\"maxErrorGroups\":null}"
      })
  void anInvalidCheckConfigurationGivesCantTellNamingTheMember(String config) throws Exception {
    Runs.Run run =
        withConfiguration(tmp, Map.of("a.xml", TestBundles.collection(badCount("F1"))), config);
    CheckResult.Test test = run.test();
    assertThat(test.outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(test.reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(run.result().limitations()).containsExactly("CHECK_CONFIGURATION_INVALID");
    String member = config.substring(2, config.indexOf('"', 2));
    assertThat(Runs.string(Runs.member(run.json(), "problem", "member"))).isEqualTo(member);
    assertThat(Runs.string(Runs.member(run.json(), "problem", "code")))
        .isEqualTo("CHECK_CONFIGURATION_INVALID");
    assertThat(run.count("files")).isZero();
    assertThat(run.json().members()).doesNotContainKey("checkConfiguration");
  }

  @Test
  void theFirstInvalidMemberInCodePointOrderIsNamed() throws Exception {
    Runs.Run run =
        withConfiguration(
            tmp,
            Map.of("a.xml", TestBundles.collection()),
            "{\"zeta\":1,\"maxOccurrencesPerGroup\":0,\"Alpha\":2}");
    assertThat(Runs.string(Runs.member(run.json(), "problem", "member"))).isEqualTo("Alpha");
  }

  @Test
  void theSameInputGivesTheSameBytes() throws Exception {
    Map<String, String> files =
        Map.of(
            "a.xml", TestBundles.collection(badCount("F1"), "<t:Feature gml:id=\"F2\"/>"),
            "b/c.xml", "<other/>",
            "d.xml", "<!DOCTYPE x><x/>");
    String first = Runs.standard(tmp, files).evidence();
    String second = Runs.standard(tmp, files).evidence();
    assertThat(second).isEqualTo(first);
    assertThat(first).endsWith("}\n");
  }

  @Test
  void millionsOfIdenticalErrorsStayOneGroupWithAnExactCount() throws Exception {
    StringBuilder sb =
        new StringBuilder(
            "<t:Collection xmlns:t=\"http://example.org/t\" xmlns:gml=\"http://www.opengis.net/gml/3.2\">");
    int n = 20_000;
    for (int i = 0; i < n; i++) {
      sb.append("<t:member>").append(badCount("F" + i)).append("</t:member>");
    }
    sb.append("</t:Collection>");
    Runs.Run run = Runs.standard(tmp, sb.toString());
    assertThat(run.constraints()).containsExactly("cvc-datatype-valid.1.2.1", "cvc-type.3.1.3");
    assertThat(Runs.number(Runs.member(run.groups().get(0), "count"))).isEqualTo(n);
    assertThat(occurrences(run.groups().get(0))).hasSize(100);
    assertThat(run.count("errors")).isEqualTo(2L * n);
    assertThat(run.count("groupsOmitted")).isZero();
  }

  @Test
  void manyDistinctMessagesAreCountedButNotKept() throws Exception {
    StringBuilder sb = new StringBuilder("<t:Collection xmlns:t=\"http://example.org/t\">");
    int n = 5_000;
    for (int i = 0; i < n; i++) {
      sb.append("<t:member><e").append(i).append("/></t:member>");
    }
    sb.append("</t:Collection>");
    Runs.Run run = Runs.standard(tmp, sb.toString());
    assertThat(run.count("groups")).isEqualTo(100);
    assertThat(run.count("groupsOmitted")).isEqualTo(n - 100L);
    assertThat(run.count("errors")).isEqualTo(n);
    assertThat(Runs.number(Runs.member(Objects.requireNonNull(run.result().details()), "errors")))
        .isEqualTo(n);
  }
}
