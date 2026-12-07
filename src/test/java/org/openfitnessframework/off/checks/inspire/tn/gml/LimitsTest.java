package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-8: the fixed limits; a file exactly at a limit is read normally. */
class LimitsTest {

  private static final String GML = "xmlns:gml=\"http://www.opengis.net/gml/3.2\"";
  private static final int VALUE = Limit.VALUE_LENGTH.value();

  @TempDir Path dir;

  private GmlSnapshot read(String doc) {
    return Snapshots.readOne(dir, doc);
  }

  private static void assertReadNormally(GmlSnapshot result) {
    assertThat(result.problems()).isEmpty();
    assertThat(result.files()).extracting(FileResult::outcome).containsExactly(FileOutcome.READ);
  }

  private static void assertLimit(
      GmlSnapshot result, Limit limit, int line, int column, FileOutcome outcome) {
    assertThat(result.problems())
        .extracting(
            ReadingProblem::code,
            ReadingProblem::limit,
            ReadingProblem::line,
            ReadingProblem::column)
        .containsExactly(tuple(ProblemCode.LIMIT_EXCEEDED, limit, line, column));
    assertThat(result.files()).extracting(FileResult::outcome).containsExactly(outcome);
    assertThat(result.problems().get(0).message()).contains(limit.description());
  }

  private static String nested(int depth) {
    StringBuilder sb = new StringBuilder("<e0 " + GML + " gml:id=\"root\">");
    for (int i = 1; i < depth; i++) {
      sb.append("<e").append(i).append('>');
    }
    for (int i = depth - 1; i >= 1; i--) {
      sb.append("</e").append(i).append('>');
    }
    return sb.append("</e0>").toString();
  }

  @Test
  void depth() {
    assertReadNormally(read(nested(100)));
    String tooDeep = nested(101);
    int column = tooDeep.indexOf("<e100>") + 1;
    assertLimit(read(tooDeep), Limit.ELEMENT_DEPTH, 1, column, FileOutcome.INCOMPLETE);
  }

  private static String attributes(int count) {
    StringBuilder sb = new StringBuilder("<a " + GML + " xmlns=\"urn:x\" gml:id=\"a\"><b");
    for (int i = 0; i < count; i++) {
      sb.append(" a").append(i).append("=\"v\"");
    }
    return sb.append(" xmlns:p=\"urn:p\"/></a>").toString();
  }

  @Test
  void attributes() {
    assertReadNormally(read(attributes(100)));
    String tooMany = attributes(101);
    int column = tooMany.indexOf("a100=") + 1;
    assertLimit(read(tooMany), Limit.ATTRIBUTES_PER_ELEMENT, 1, column, FileOutcome.INCOMPLETE);
  }

  @Test
  void attributesOnTheRootMakeTheFileNotRead() {
    StringBuilder sb = new StringBuilder("<a " + GML);
    for (int i = 0; i < 100; i++) {
      sb.append(" a").append(i).append("='v'");
    }
    sb.append(" gml:id='a'/>");
    String doc = sb.toString();
    assertLimit(
        read(doc),
        Limit.ATTRIBUTES_PER_ELEMENT,
        1,
        doc.indexOf(" gml:id='a'") + 2,
        FileOutcome.NOT_READ);
  }

  @Test
  void names() {
    String name = "n".repeat(1000);
    assertReadNormally(read("<a " + GML + " gml:id=\"a\"><" + name + " " + name + "=\"v\"/></a>"));
    assertReadNormally(
        read(
            "<a "
                + GML
                + " xmlns:"
                + name
                + "=\"urn:p\" gml:id=\"a\"><"
                + name
                + ":"
                + name
                + "/></a>"));

    String element = "<a " + GML + " gml:id=\"a\"><" + name + "n/></a>";
    assertLimit(
        read(element), Limit.NAME_LENGTH, 1, element.indexOf("<nnn") + 1, FileOutcome.INCOMPLETE);
    String attribute = "<a " + GML + " gml:id=\"a\"><b x" + name + "=\"v\"/></a>";
    assertLimit(
        read(attribute),
        Limit.NAME_LENGTH,
        1,
        attribute.indexOf(" xn") + 2,
        FileOutcome.INCOMPLETE);
    String prefix = "<a " + GML + " gml:id=\"a\"><p" + name + ":b/></a>";
    assertLimit(
        read(prefix), Limit.NAME_LENGTH, 1, prefix.indexOf("<p") + 1, FileOutcome.INCOMPLETE);
  }

  @Test
  void textNodes() {
    String head = "<a " + GML + " gml:id=\"a\"><b>";
    assertReadNormally(read(head + "x".repeat(VALUE) + "</b></a>"));
    // references count as the one character they stand for, CR LF as one
    assertReadNormally(read(head + "&amp;&#x1F600;\r\n" + "x".repeat(VALUE - 3) + "</b></a>"));
    assertLimit(
        read(head + "x".repeat(VALUE + 1) + "</b></a>"),
        Limit.VALUE_LENGTH,
        1,
        head.length() + 1,
        FileOutcome.INCOMPLETE);
  }

  @Test
  void attributeValues() {
    String head = "<a " + GML + " gml:id=\"a\"><b v='";
    assertReadNormally(read(head + "x".repeat(VALUE) + "'/></a>"));
    assertLimit(
        read(head + "x".repeat(VALUE + 1) + "'/></a>"),
        Limit.VALUE_LENGTH,
        1,
        head.indexOf("v='") + 1,
        FileOutcome.INCOMPLETE);
  }

  @Test
  void commentsCdataAndProcessingInstructionsCountAsTextNodes() {
    String head = "<a " + GML + " gml:id=\"a\">";
    int column = head.length() + 1;
    assertReadNormally(read(head + "<!--" + "x".repeat(VALUE) + "--></a>"));
    assertLimit(
        read(head + "<!--" + "x".repeat(VALUE + 1) + "--></a>"),
        Limit.VALUE_LENGTH,
        1,
        column,
        FileOutcome.INCOMPLETE);
    assertReadNormally(read(head + "<![CDATA[" + "x".repeat(VALUE) + "]]></a>"));
    assertLimit(
        read(head + "<![CDATA[" + "x".repeat(VALUE + 1) + "]]></a>"),
        Limit.VALUE_LENGTH,
        1,
        column,
        FileOutcome.INCOMPLETE);
    assertLimit(
        read(head + "<?pi " + "x".repeat(VALUE) + "?></a>"),
        Limit.VALUE_LENGTH,
        1,
        column,
        FileOutcome.INCOMPLETE);
  }

  @Test
  void markupInsideCommentsCdataAndValuesIsNotMistakenForTags() {
    GmlSnapshot result =
        read(
            "<?xml version='1.0'?><?pi a?b ?>\n<a "
                + GML
                + " gml:id=\"a\" t='x>y' u=\"<!--\"><!-- <b> -- -->"
                + "<![CDATA[ <c gml:id='no'> ]] ]]><d gml:id=\"d\" ><e / ></d >"
                + "&lt;&amp;&#60;</a >");
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_READ);
    // '<' in an attribute value is not well-formed; what the guard counts stays aligned
    GmlSnapshot ok =
        read(
            "<?xml version='1.0'?><?pi a?b ?>\n<a "
                + GML
                + " gml:id=\"a\" t='x>y' u=\"--\"><!-- <b> - -->"
                + "<![CDATA[ <c gml:id='no'> ]] ]]><d gml:id=\"d\" ><e /></d >"
                + "&lt;&amp;&#60;</a >");
    assertThat(ok.problems()).isEmpty();
    assertThat(ok.objects())
        .extracting(GmlObject::gmlId, GmlObject::line, GmlObject::column)
        .containsExactly(tuple("a", 2, 1), tuple("d", 2, 119));
  }

  @Test
  void malformedTagsStillEndInAProblem() {
    for (String doc :
        new String[] {
          "<a " + GML + " gml:id='a'><b x y='1' z/></a>",
          "<a " + GML + " gml:id='a'><b x=y/></a>",
          "<a " + GML + " gml:id='a'><b x='1'/ ></a>",
          "<a " + GML + " gml:id='a'><b x/></a>",
          "<a " + GML + " gml:id='a'><b x></a>",
          "<a " + GML + " gml:id='a'><!ELEMENT x><b/></a>",
          "<a " + GML + " gml:id='a'><!DOCTYPE x></a>",
          "<a " + GML + " gml:id='a'><!x></a>",
          "<a " + GML + " gml:id='a'>&" + "x".repeat(40) + "</a>",
        }) {
      GmlSnapshot result = read(doc);
      assertThat(result.files())
          .as(doc)
          .extracting(FileResult::outcome)
          .containsExactly(FileOutcome.INCOMPLETE);
    }
  }
}
