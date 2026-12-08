package org.openfitnessframework.off.checks.inspire.tn.evidence;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.gml.ElementPath;
import org.openfitnessframework.off.checks.inspire.tn.gml.Limit;
import org.openfitnessframework.off.checks.inspire.tn.gml.ProblemCode;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReadingProblem;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

/**
 * The shared evidence parts (PROJ-5 AC-15 to AC-19, reused by PROJ-6): check configuration,
 * findings and caps, JSON output, file messages, paths.
 */
class EvidencePartsTest {

  private static CheckSettings.Read settings(String json) {
    Validation<JsonValue> parsed = OffJson.parse(json.getBytes(StandardCharsets.UTF_8));
    return CheckSettings.read((JsonObject) parsed.value());
  }

  @Test
  void theCapsDefaultTo100AndAcceptIntegersFrom1To10000() {
    assertThat(CheckSettings.read(null).settings()).isEqualTo(new CheckSettings(100, 100));
    assertThat(settings("{}").settings()).isEqualTo(new CheckSettings(100, 100));
    assertThat(settings("{\"maxErrorGroups\": 1, \"maxOccurrencesPerGroup\": 10000}").settings())
        .isEqualTo(new CheckSettings(1, 10_000));
  }

  @Test
  void anotherMemberOrAnInvalidValueNamesTheMember() {
    assertThat(settings("{\"maxErrorGroups\": 0}").invalidMember()).isEqualTo("maxErrorGroups");
    assertThat(settings("{\"maxErrorGroups\": 10001}").invalidMember()).isEqualTo("maxErrorGroups");
    assertThat(settings("{\"maxErrorGroups\": 1.5}").invalidMember()).isEqualTo("maxErrorGroups");
    assertThat(settings("{\"maxOccurrencesPerGroup\": \"5\"}").invalidMember())
        .isEqualTo("maxOccurrencesPerGroup");
    assertThat(settings("{\"maxErrorGroups\": 5, \"other\": 1}").invalidMember())
        .isEqualTo("other");
    assertThat(settings("{\"zeta\": 1, \"alpha\": 2}").invalidMember()).isEqualTo("alpha");
    assertThat(settings("{\"maxErrorGroups\": -3}").settings()).isNull();
    JsonObject withNull =
        new JsonObject(
            Map.<String, JsonValue>of(
                "maxErrorGroups", new JsonString("x"), "b", new JsonNumber("1")));
    assertThat(CheckSettings.read(withNull).invalidMember()).isEqualTo("b");
  }

  @Test
  void findingsKeepTheFirstGroupsAndOccurrencesAndCountTheRest() {
    Findings f = new Findings(2, 2);
    for (int i = 0; i < 5; i++) {
      f.add("c", "m1", 0, "a", 1, i + 1, () -> null);
    }
    f.add("c", "m2", 1, "b", 1, 1, () -> null);
    f.add("c", "m3", 1, "b", 2, 1, () -> null);
    f.add("c", "m4", 1, "b", 3, 1, () -> null);
    f.add("c", "m3", 1, "b", 4, 1, () -> null);
    f.add("c", "m1", 1, "b", 5, 1, () -> null);
    assertThat(f.groups()).extracting(Findings.Group::message).containsExactly("m1", "m2");
    Findings.Group first = f.groups().iterator().next();
    assertThat(first.count()).isEqualTo(6);
    assertThat(first.files()).isEqualTo(2);
    assertThat(first.occurrences()).hasSize(2);
    assertThat(f.groupsOmitted()).isEqualTo(2);
    assertThat(f.truncated()).isTrue();
  }

  @Test
  void findingsTellWhetherAnOccurrenceIsListedAndKeepItsTarget() {
    Findings f = new Findings(1, 1);
    assertThat(f.add("A", "m", 0, "a.gml", 1, 1, () -> null, "#x")).isTrue();
    assertThat(f.add("A", "m", 0, "a.gml", 2, 1, () -> null, "#y")).isFalse();
    assertThat(f.add("B", "m", 0, "a.gml", 3, 1, () -> null, null)).isFalse();
    Findings.Group g = f.groups().iterator().next();
    assertThat(g.count()).isEqualTo(2);
    assertThat(g.occurrences()).extracting(Findings.Occurrence::target).containsExactly("#x");
    assertThat(f.truncated()).isTrue();
  }

  @Test
  void plainUrisAndMessageNamesFollowTheEvidenceRule() {
    assertThat(PlainUris.isPlainAbsoluteUri("urn:x:y")).isTrue();
    assertThat(PlainUris.isPlainAbsoluteUri("https://h/p?q")).isFalse();
    assertThat(PlainUris.isPlainAbsoluteUri("x".repeat(PlainUris.MAX_LENGTH + 1))).isFalse();
    PathNamespaces n = new PathNamespaces();
    assertThat(n.qualified("urn:a", "x")).isEqualTo("ns:x");
    assertThat(n.qualified("urn:a", "y")).isEqualTo("ns:y");
    assertThat(n.map()).containsEntry("ns", "urn:a");
  }

  @Test
  void findingsWithinTheCapsAreNotTruncated() {
    Findings f = new Findings(5, 5);
    f.add("c", "m", 0, "a", 1, 1, () -> null);
    assertThat(f.truncated()).isFalse();
    assertThat(f.groupsOmitted()).isZero();
  }

  @Test
  void theOmittedGroupSetCountsDistinctHashesIncludingZeroAndGrows() {
    Findings.LongSet set = new Findings.LongSet();
    set.add(0);
    set.add(0);
    for (long i = 1; i <= 1000; i++) {
      set.add(i * 0x9E3779B97F4A7C15L);
      set.add(i * 0x9E3779B97F4A7C15L);
    }
    assertThat(set.size()).isEqualTo(1001);
    assertThat(Findings.hash("a")).isNotEqualTo(Findings.hash("b"));
    assertThat(Findings.hash("Ā")).isNotEqualTo(Findings.hash("\u0001"));
  }

  @Test
  void jsonOutputEscapesAndIndentsDeterministically() throws Exception {
    StringWriter w = new StringWriter();
    JsonOut out = new JsonOut(w);
    out.beginObject();
    out.member("s", "q\"b\\n\nr\rt\tc\u0001l p ");
    out.member("pair", "😀");
    out.member("lone", "a\uD800b\uDC00");
    out.member("n", 3L);
    out.member("t", true);
    out.member("f", false);
    out.name("e").beginArray().endArray();
    out.name("o").beginObject().endObject();
    out.name("a").beginArray().value("x").value(1L).value(false).endArray();
    out.endObject();
    out.finish();
    assertThat(w.toString())
        .isEqualTo(
            """
            {
              "s": "q\\"b\\\\n\\nr\\rt\\tc\\u0001l\\u2028p\\u2029",
              "pair": "\uD83D\uDE00",
              "lone": "a\\ud800b\\udc00",
              "n": 3,
              "t": true,
              "f": false,
              "e": [],
              "o": {},
              "a": [
                "x",
                1,
                false
              ]
            }
            """);
  }

  @Test
  void fileProblemsHaveFixedEnglishMessages() {
    assertThat(FileProblems.message(problem(ProblemCode.XML_NOT_WELL_FORMED, null)))
        .isEqualTo("The file is not well-formed XML.");
    assertThat(FileProblems.message(problem(ProblemCode.ENCODING_ERROR, null)))
        .startsWith("The file cannot be decoded");
    assertThat(FileProblems.message(problem(ProblemCode.DTD_NOT_ALLOWED, null)))
        .contains("DOCTYPE");
    assertThat(FileProblems.message(problem(ProblemCode.LIMIT_EXCEEDED, Limit.ELEMENT_DEPTH)))
        .isEqualTo("A reading limit is exceeded: element nesting depth above 100.");
    assertThat(FileProblems.message(problem(ProblemCode.FILE_UNREADABLE, null)))
        .isEqualTo("The file cannot be read.");
  }

  @Test
  void prefixesThatTwoDocumentsBindDifferentlyGetNumberedAliases() {
    PathNamespaces ns = new PathNamespaces();
    ElementPath a =
        new ElementPath(
            true, List.of(new ElementPath.Step("p", "urn:one", "A", 1, null, null, null)));
    ElementPath b =
        new ElementPath(
            true, List.of(new ElementPath.Step("p", "urn:two", "B", 1, null, null, null)));
    ElementPath c =
        new ElementPath(
            true, List.of(new ElementPath.Step("", "urn:three", "C", 1, null, null, null)));
    ElementPath d =
        new ElementPath(
            true, List.of(new ElementPath.Step("", "urn:four", "D", 1, null, null, null)));
    ElementPath e =
        new ElementPath(true, List.of(new ElementPath.Step("", "", "E", 1, null, null, null)));
    assertThat(ns.render(a)).isEqualTo("/p:A");
    assertThat(ns.render(b)).isEqualTo("/p_2:B");
    assertThat(ns.render(a)).isEqualTo("/p:A");
    assertThat(ns.render(c)).isEqualTo("/C");
    assertThat(ns.render(d)).isEqualTo("/ns_2:D");
    assertThat(ns.render(e)).isEqualTo("/E");
    assertThat(ns.map())
        .containsExactly(
            Map.entry("", "urn:three"),
            Map.entry("ns_2", "urn:four"),
            Map.entry("p", "urn:one"),
            Map.entry("p_2", "urn:two"));
    assertThat(CodePoints.compare("a", "ab")).isNegative();
    assertThat(CodePoints.compare("😀", "￿")).isPositive();
  }

  @Test
  void aStepIsIndexedOnlyIfItsParentHasSeveralChildrenOfItsName() {
    ElementPath.Counter counter = new ElementPath.Counter();
    counter.increment();
    ElementPath.Step step = new ElementPath.Step("p", "u", "a", 1, counter, null, null);
    assertThat(step.indexed()).isFalse();
    counter.increment();
    assertThat(counter.count()).isEqualTo(2);
    assertThat(step.indexed()).isTrue();
    assertThat(new ElementPath.Step("p", "u", "a", 0, counter, null, null).indexed()).isFalse();
    assertThat(new ElementPath.Step("p", "u", "a", 1, null, null, null).indexed()).isFalse();
  }

  private static ReadingProblem problem(ProblemCode code, @Nullable Limit limit) {
    return new ReadingProblem(code, "a.xml", 1, 1, limit, null, 0, 0);
  }
}
