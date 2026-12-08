package org.openfitnessframework.off.checks.inspire.tn.resolution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.openfitnessframework.off.checks.inspire.tn.resolution.Data.json;

import java.io.StringWriter;
import java.util.List;
import javax.xml.namespace.QName;
import org.junit.jupiter.api.Test;
import org.openfitnessframework.off.checks.inspire.tn.evidence.JsonOut;

/** AC-2, AC-11, AC-20: reading, validating and writing the resolution parameters. */
class ResolutionParametersTest {

  private static String name(String local) {
    return "{\"namespace\": \"urn:n\", \"localName\": \"" + local + "\"}";
  }

  private static String rule(String template, String... parts) {
    StringBuilder sb =
        new StringBuilder("{\"property\": ").append(name("id")).append(", \"parts\": [");
    for (int i = 0; i < parts.length; i++) {
      sb.append(i == 0 ? "" : ", ").append(name(parts[i]));
    }
    return sb.append("], \"template\": \"").append(template).append("\"}").toString();
  }

  @Test
  void absentMembersTakeTheirDefaults() {
    ResolutionParameters p = ResolutionParameters.read(json("{\"properties\": []}"));
    assertThat(p).isEqualTo(ResolutionParameters.DEFAULTS);
    assertThat(p.fragmentScope()).isEqualTo(FragmentScope.FILE);
    assertThat(p.firstInvalidRule()).isEqualTo(-1);
    assertThat(p.reader().rules()).isEmpty();
  }

  @Test
  void readsAllMembersInOrder() {
    ResolutionParameters p =
        ResolutionParameters.read(
            json(
                "{\"fragmentScope\": \"snapshot\", \"internalUriPrefixes\": [\"urn:b:\", \"urn:a:\"],"
                    + " \"identifierRules\": ["
                    + rule("{namespace}/{localId}", "namespace", "localId")
                    + "]}"));
    assertThat(p.fragmentScope()).isEqualTo(FragmentScope.SNAPSHOT);
    assertThat(p.internalUriPrefixes()).containsExactly("urn:b:", "urn:a:");
    assertThat(p.identifierRules()).hasSize(1);
    assertThat(p.identifierRules().get(0).parts())
        .containsExactly(new QName("urn:n", "namespace"), new QName("urn:n", "localId"));
    assertThat(p.firstInvalidRule()).isEqualTo(-1);
    assertThat(p.reader().rules()).hasSize(1);
  }

  @Test
  void rulesThatPROJ4RejectsAreInvalid() {
    for (String bad :
        List.of(
            rule("{namespace}/{other}", "namespace"),
            rule("{namespace", "namespace"),
            rule("namespace}", "namespace"),
            rule("plain", "namespace"),
            "{\"property\": "
                + name("id")
                + ", \"parts\": ["
                + name("a")
                + ", {\"namespace\": \"urn:other\", \"localName\": \"a\"}], \"template\": \"{a}\"}")) {
      ResolutionParameters p =
          ResolutionParameters.read(
              json(
                  "{\"identifierRules\": ["
                      + rule("{namespace}", "namespace")
                      + ", "
                      + bad
                      + "]}"));
      assertThat(p.firstInvalidRule()).as(bad).isEqualTo(1);
      assertThat(p.identifierRules().get(1).rule()).isNull();
      assertThatThrownBy(p::reader).isInstanceOf(IllegalStateException.class);
    }
  }

  @Test
  void parametersOfAnotherShapeAreAProgrammingError() {
    for (String bad :
        List.of(
            "{\"fragmentScope\": \"everywhere\"}",
            "{\"fragmentScope\": 1}",
            "{\"internalUriPrefixes\": []}",
            "{\"internalUriPrefixes\": \"urn:x\"}",
            "{\"internalUriPrefixes\": [\"\"]}",
            "{\"internalUriPrefixes\": [1]}",
            "{\"identifierRules\": [1]}",
            "{\"identifierRules\": [{\"property\": " + name("id") + ", \"template\": \"{a}\"}]}",
            "{\"identifierRules\": [{\"property\": "
                + name("id")
                + ", \"parts\": ["
                + name("a")
                + "]}]}",
            "{\"identifierRules\": [{\"property\": {\"namespace\": \"x\"}, \"parts\": ["
                + name("a")
                + "], \"template\": \"{a}\"}]}",
            "{\"identifierRules\": [{\"property\": "
                + name("id")
                + ", \"parts\": [{\"namespace\": \"x\", \"localName\": \"\"}], \"template\":"
                + " \"{a}\"}]}",
            "{\"identifierRules\": [{\"property\": "
                + name("id")
                + ", \"parts\": [{\"localName\": \"a\"}], \"template\": \"{a}\"}]}",
            "{\"identifierRules\": [{\"property\": 1, \"parts\": [], \"template\": \"{a}\"}]}")) {
      assertThatThrownBy(() -> ResolutionParameters.read(json(bad)))
          .as(bad)
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void writesTheEffectiveParameters() throws Exception {
    StringWriter w = new StringWriter();
    JsonOut out = new JsonOut(w);
    out.beginObject();
    ResolutionParameters.read(
            json(
                "{\"internalUriPrefixes\": [\"urn:a:\"], \"identifierRules\": ["
                    + rule("{x}", "x")
                    + "]}"))
        .write(out);
    out.endObject();
    out.finish();
    assertThat(w.toString())
        .contains("\"fragmentScope\": \"file\"")
        .contains("\"internalUriPrefixes\": [")
        .contains("\"urn:a:\"")
        .contains("\"template\": \"{x}\"")
        .contains("\"localName\": \"x\"");
    StringWriter empty = new StringWriter();
    JsonOut o2 = new JsonOut(empty);
    o2.beginObject();
    ResolutionParameters.DEFAULTS.write(o2);
    o2.endObject();
    o2.finish();
    assertThat(empty.toString()).contains("\"identifierRules\": []");
  }

  @Test
  void fragmentScopesHaveTheirParameterValues() {
    assertThat(FragmentScope.of("file")).isEqualTo(FragmentScope.FILE);
    assertThat(FragmentScope.of("snapshot")).isEqualTo(FragmentScope.SNAPSHOT);
    assertThat(FragmentScope.of("File")).isNull();
    assertThat(FragmentScope.SNAPSHOT.json()).isEqualTo("snapshot");
  }
}
