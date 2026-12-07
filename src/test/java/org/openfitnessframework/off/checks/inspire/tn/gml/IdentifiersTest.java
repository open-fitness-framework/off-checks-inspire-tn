package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.List;
import javax.xml.namespace.QName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-14 to AC-17, EC-12 and EC-13: identifiers. */
class IdentifiersTest {

  private static final String NET = "http://inspire.ec.europa.eu/schemas/net/4.0";
  private static final String BASE = "http://inspire.ec.europa.eu/schemas/base/3.3";
  private static final String TBASE = "urn:x-test:base";

  static final IdentifierRule INSPIRE_ID =
      IdentifierRule.of(
          new QName(NET, "inspireId"),
          List.of(new QName(BASE, "namespace"), new QName(BASE, "localId")),
          "{namespace}/{localId}");

  @TempDir Path dir;

  private static IdentifierRule testRule(String template) {
    return IdentifierRule.of(
        new QName(TBASE, "inspireId"),
        List.of(
            new QName(TBASE, "namespace"),
            new QName(TBASE, "localId"),
            new QName(TBASE, "versionId")),
        template);
  }

  @Test
  void indexesGmlIdentifierAndCompositeRulesAcrossFiles() throws Exception {
    GmlSnapshot result =
        GmlReader.withRules(List.of(INSPIRE_ID))
            .read(
                SnapshotFiles.of(Fixtures.dir("road-network"), List.of("roads.gml", "nodes.gml")));
    assertThat(result.objectsByIdentifier("http://data.example.org/tn", "RoadLink_1"))
        .extracting(GmlObject::gmlId)
        .containsExactly("RoadLink_1");
    assertThat(result.objectsByIdentifier("RoadNode_1"))
        .extracting(GmlObject::gmlId)
        .containsExactly("RoadNode_1");
    assertThat(result.objectsByIdentifier("https://data.example.org/tn/RoadLink_1"))
        .extracting(GmlObject::gmlId)
        .containsExactly("RoadLink_1");
    assertThat(result.objectsByIdentifier("https://data.example.org/tn/RoadNode_2"))
        .extracting(GmlObject::file)
        .containsExactly("nodes.gml");
    assertThat(result.ruleMatches(0)).isEqualTo(2);
    assertThat(result.ruleIncomplete(0)).isZero();
    assertThat(result.rules()).containsExactly(INSPIRE_ID);
    assertThat(result.identifiers())
        .extracting(Identifier::value, Identifier::isGmlIdentifier)
        .containsExactly(
            tuple("https://data.example.org/tn/RoadNode_2", false),
            tuple("RoadLink_1", true),
            tuple("https://data.example.org/tn/RoadLink_1", false),
            tuple("RoadNode_1", true));
  }

  @Test
  void trimsAndComparesExactly() {
    GmlSnapshot result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "<wfs:member><tn:A gml:id=\"a\"><gml:identifier codeSpace=\"cs\">"
                    + " \t\nhttp://a/b\r\n </gml:identifier></tn:A></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"b\"><gml:identifier>http://a/b/</gml:identifier>"
                    + "</tn:A></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"c\"><gml:identifier>HTTP://a/b</gml:identifier>"
                    + "</tn:A></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"d\"><gml:identifier>"
                    + "<![CDATA[https://a/b]]></gml:identifier></tn:A></wfs:member>"));
    assertThat(result.objectsByIdentifier("http://a/b"))
        .extracting(GmlObject::gmlId)
        .containsExactly("a");
    assertThat(result.objectsByIdentifier("cs", "http://a/b")).hasSize(1);
    assertThat(result.objectsByIdentifier(null, "http://a/b")).isEmpty();
    assertThat(result.objectsByIdentifier("other", "http://a/b")).isEmpty();
    assertThat(result.objectsByIdentifier(null, "http://a/b/"))
        .extracting(GmlObject::gmlId)
        .containsExactly("b");
    assertThat(result.objectsByIdentifier("https://a/b"))
        .extracting(GmlObject::gmlId)
        .containsExactly("d");
    assertThat(result.objectsByIdentifier("http://a/b ")).isEmpty();
    assertThat(result.objectsByIdentifier("http://A/b")).isEmpty();
    assertThat(result.identifiersHeldBySeveralObjects()).isZero();
  }

  @Test
  void anIdentifierWithoutCodeSpaceIsIndexedWithNone() {
    GmlSnapshot result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "<wfs:member><tn:A gml:id=\"a\"><gml:identifier>id-1</gml:identifier>"
                    + "<tn:p><gml:identifier>not-direct</gml:identifier></tn:p></tn:A></wfs:member>"
                    + "<wfs:member><gml:identifier>outside</gml:identifier></wfs:member>"));
    assertThat(result.identifiers()).containsExactly(new Identifier(0, null, "id-1", -1));
    assertThat(result.objectsByIdentifier(null, "id-1")).hasSize(1);
    assertThat(result.objectsByIdentifier("not-direct")).isEmpty();
  }

  @Test
  void duplicatesAreKeptAndCounted() {
    GmlSnapshot result =
        Snapshots.readOne(
            dir,
            Snapshots.collection(
                "<wfs:member><tn:A gml:id=\"a\"><gml:identifier>x</gml:identifier>"
                    + "<tn:B gml:id=\"b\"><gml:identifier>y</gml:identifier></tn:B></tn:A></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"c\"><gml:identifier codeSpace=\"o\">x</gml:identifier>"
                    + "</tn:A></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"d\"><gml:identifier>x</gml:identifier>"
                    + "<gml:identifier>y</gml:identifier></tn:A></wfs:member>"
                    + "<wfs:member><tn:A gml:id=\"e\"><gml:identifier>z</gml:identifier>"
                    + "<gml:identifier>z</gml:identifier></tn:A></wfs:member>"));
    assertThat(result.objectsByIdentifier("x"))
        .extracting(GmlObject::gmlId)
        .containsExactly("a", "c", "d");
    assertThat(result.objectsByIdentifier(null, "x"))
        .extracting(GmlObject::gmlId)
        .containsExactly("a", "d");
    assertThat(result.objectsByIdentifier("z")).extracting(GmlObject::gmlId).containsExactly("e");
    assertThat(result.identifiersHeldBySeveralObjects()).isEqualTo(2);
    assertThat(result.objectsByIdentifier("nothing")).isEmpty();
  }

  @Test
  void compositeRulesJoinValuesAndCountIncompleteProperties() {
    IdentifierRule full = testRule("{namespace}/{localId}");
    IdentifierRule versioned = testRule("{namespace}/{localId}@{versionId}");
    IdentifierRule other =
        IdentifierRule.of(
            new QName("urn:x-test:tn", "code"), List.of(new QName("urn:x-test:tn", "v")), "c:{v}");
    GmlSnapshot result =
        Snapshots.read(
            List.of(full, versioned, other),
            Snapshots.in(dir)
                .file(
                    "data.gml",
                    Snapshots.collection(
                        "<wfs:member><tn:A gml:id=\"a\"><base:inspireId><base:Identifier>"
                            + "<base:localId> L1 </base:localId><base:namespace>NS</base:namespace>"
                            + "<base:localId>ignored</base:localId>"
                            + "</base:Identifier></base:inspireId>"
                            + "<tn:code><tn:v>9</tn:v></tn:code></tn:A></wfs:member>"
                            + "<wfs:member><tn:A gml:id=\"b\"><base:inspireId><base:Identifier>"
                            + "<base:localId>L2</base:localId>"
                            + "</base:Identifier></base:inspireId></tn:A></wfs:member>"
                            + "<wfs:member><tn:A gml:id=\"c\"><base:inspireId>"
                            + "<base:namespace>NS</base:namespace><base:localId/>"
                            + "<base:versionId>3</base:versionId>"
                            + "</base:inspireId></tn:A></wfs:member>"
                            + "<wfs:member><tn:A gml:id=\"d\"><tn:p><base:inspireId>"
                            + "<base:namespace>NS</base:namespace><base:localId>L4</base:localId>"
                            + "</base:inspireId></tn:p></tn:A></wfs:member>"
                            + "<wfs:member><base:inspireId><base:namespace>NS</base:namespace>"
                            + "<base:localId>L5</base:localId></base:inspireId></wfs:member>"))
                .single("data.gml"));
    assertThat(result.identifiers())
        .extracting(Identifier::objectIndex, Identifier::value, Identifier::rule)
        .containsExactly(
            tuple(0, "NS/L1", 0), tuple(0, "c:9", 2), tuple(2, "NS/", 0), tuple(2, "NS/@3", 1));
    assertThat(result.problems()).isEmpty();
    assertThat(result.ruleMatches(0)).isEqualTo(2);
    assertThat(result.ruleIncomplete(0)).isEqualTo(1);
    assertThat(result.ruleMatches(1)).isEqualTo(1);
    assertThat(result.ruleIncomplete(1)).isEqualTo(2);
    assertThat(result.ruleMatches(2)).isEqualTo(1);
    assertThat(result.objectsByIdentifier("NS/L1"))
        .extracting(GmlObject::gmlId)
        .containsExactly("a");
    assertThat(result.objectsByIdentifier(null, "NS/L1")).isEmpty();
  }

  @Test
  void twoRulesWithTheSameResultIndexOnce() {
    IdentifierRule a = testRule("{namespace}/{localId}");
    IdentifierRule b =
        IdentifierRule.of(
            new QName(TBASE, "inspireId"),
            List.of(new QName(TBASE, "localId"), new QName(TBASE, "namespace")),
            "{namespace}/{localId}");
    GmlSnapshot result =
        Snapshots.read(
            List.of(a, b),
            Snapshots.in(dir)
                .file(
                    "data.gml",
                    Snapshots.collection(
                        "<wfs:member><tn:A gml:id=\"a\"><gml:identifier>NS/L</gml:identifier>"
                            + "<base:inspireId><base:namespace>NS</base:namespace>"
                            + "<base:localId>L</base:localId></base:inspireId></tn:A></wfs:member>"))
                .single("data.gml"));
    assertThat(result.identifiers())
        .extracting(Identifier::value, Identifier::rule)
        .containsExactly(tuple("NS/L", -1), tuple("NS/L", 0));
    assertThat(result.objectsByIdentifier("NS/L")).hasSize(1);
    assertThat(result.identifiersHeldBySeveralObjects()).isZero();
    assertThat(result.ruleMatches(1)).isEqualTo(1);
  }

  @Test
  void rulesValidateTheirTemplate() {
    QName p = new QName("urn:p", "p");
    List<QName> children = List.of(new QName("urn:p", "a"), new QName("urn:p", "b"));
    IdentifierRule rule = IdentifierRule.of(p, children, "x{a}-{b}y");
    assertThat(rule.property()).isEqualTo(p);
    assertThat(rule.children()).isEqualTo(children);
    assertThat(rule.template()).isEqualTo("x{a}-{b}y");
    assertThat(rule.needs(0)).isTrue();
    assertThat(rule.join(new String[] {"1", "2"})).isEqualTo("x1-2y");
    assertThat(rule)
        .isEqualTo(IdentifierRule.of(p, children, "x{a}-{b}y"))
        .hasSameHashCodeAs(IdentifierRule.of(p, children, "x{a}-{b}y"));
    assertThat(rule).isNotEqualTo(IdentifierRule.of(p, children, "{a}")).isNotEqualTo("x");
    assertThat(rule)
        .isNotEqualTo(IdentifierRule.of(new QName("urn:q", "p"), children, "x{a}-{b}y"));
    assertThat(rule).isNotEqualTo(IdentifierRule.of(p, children.subList(0, 1), "x{a}-{a}y"));
    assertThat(rule.toString()).contains("x{a}-{b}y");
    assertThat(IdentifierRule.of(p, children, "{b}").needs(0)).isFalse();
    for (String bad : new String[] {"", "abc", "{a", "a}", "{c}", "{}"}) {
      assertThatThrownBy(() -> IdentifierRule.of(p, children, bad))
          .as(bad)
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() ->
            IdentifierRule.of(p, List.of(new QName("urn:x", "a"), new QName("urn:y", "a")), "{a}"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(GmlReader.withRules(List.of(rule)).rules()).containsExactly(rule);
  }
}
