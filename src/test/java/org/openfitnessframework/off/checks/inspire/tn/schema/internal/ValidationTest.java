package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.evidence.Findings;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;

/** AC-5, AC-8 to AC-11, EC-2 to EC-4, EC-9, EC-12: what is validated and the outcome precedence. */
class ValidationTest {

  @TempDir Path tmp;

  private static final String VALID = TestBundles.collection(TestBundles.feature("F1"));

  private static String invalidCount(String id) {
    return TestBundles.feature(id, "<t:count>not a number</t:count>");
  }

  /** A file whose root element has one attribute more than the limit of 100. */
  private static String tooManyAttributes() {
    StringBuilder sb = new StringBuilder("<t:Collection xmlns:t=\"http://example.org/t\"");
    for (int i = 0; i < 101; i++) {
      sb.append(" a").append(i).append("=\"\"");
    }
    return sb.append("/>").toString();
  }

  private static JsonObject fileLine(Runs.Run run, String file) {
    for (JsonValue v : ((JsonArray) Runs.member(run.json(), "files")).elements()) {
      JsonObject line = (JsonObject) v;
      if (Runs.string(Runs.member(line, "file")).equals(file)) {
        return line;
      }
    }
    throw new AssertionError("no file line for " + file);
  }

  @Test
  void aSnapshotWithoutFilesIsInapplicable() throws Exception {
    Runs.Run run = Runs.standard(tmp, Map.of());
    assertThat(run.test().outcome()).isEqualTo(Outcome.INAPPLICABLE);
    assertThat(run.result().limitations()).isEmpty();
    assertThat(run.count("files")).isZero();
  }

  @Test
  void validFilesPassWithCountsInTheDetails() throws Exception {
    Runs.Run run = Runs.standard(tmp, Map.of("a.xml", VALID, "b.xml", VALID));
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.count("valid")).isEqualTo(2);
    JsonObject details = java.util.Objects.requireNonNull(run.result().details());
    assertThat(details.members().keySet())
        .containsExactly("files", "invalid", "notAssessable", "errors", "warnings");
  }

  @Test
  void aSingleFileSnapshotIsValidated() throws Exception {
    Path file = tmp.resolve("single.xml");
    Files.writeString(file, VALID, StandardCharsets.UTF_8);
    byte[] bundle = TestBundles.standardZip();
    Runs.Run run =
        Runs.run(
            file,
            List.of(),
            bundle,
            Runs.parameters(bundle, TestBundles.ENTRY),
            null,
            tmp.resolve("out-single"));
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
    assertThat(Runs.string(Runs.member(fileLine(run, "single.xml"), "outcome"))).isEqualTo("valid");
  }

  @Test
  void anyValidationErrorFailsAndValidationGoesOnToTheEndOfTheFile() throws Exception {
    String doc = TestBundles.collection(invalidCount("F1"), invalidCount("F2"), invalidCount("F3"));
    Runs.Run run = Runs.standard(tmp, Map.of("a.xml", doc, "b.xml", VALID));
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.result().limitations()).isEmpty();
    // per invalid int: cvc-datatype-valid.1.2.1 and cvc-type.3.1.3
    assertThat(run.count("errors")).isEqualTo(6);
    assertThat(Runs.number(Runs.member(fileLine(run, "a.xml"), "errors"))).isEqualTo(6);
    assertThat(run.count("invalid")).isEqualTo(1);
    assertThat(run.count("valid")).isEqualTo(1);
    assertThat(run.constraints()).containsExactly("cvc-datatype-valid.1.2.1", "cvc-type.3.1.3");
    assertThat(Runs.number(Runs.member(run.groups().get(0), "count"))).isEqualTo(3);
  }

  @Test
  void aFileThatIsNotWellFormedFailsEvenIfAnotherCouldNotBeAssessed() throws Exception {
    Map<String, String> files = new LinkedHashMap<>();
    files.put("a.xml", "<t:Collection xmlns:t=\"http://example.org/t\"><t:member></t:Collection>");
    files.put("b.xml", "<!DOCTYPE x>" + VALID.substring(VALID.indexOf('\n') + 1));
    Runs.Run run = Runs.standard(tmp, files);
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints()).containsExactly("XML_NOT_WELL_FORMED", "DTD_NOT_ALLOWED");
    assertThat(Runs.string(Runs.member(fileLine(run, "a.xml"), "problem")))
        .isEqualTo("XML_NOT_WELL_FORMED");
    assertThat(Runs.string(Runs.member(fileLine(run, "a.xml"), "outcome"))).isEqualTo("invalid");
    assertThat(Runs.string(Runs.member(fileLine(run, "b.xml"), "outcome")))
        .isEqualTo("notAssessable");
    assertThat(Runs.string(Runs.member(run.groups().get(0), "message")))
        .isEqualTo("The file is not well-formed XML.");
    // the well-formedness error has the path of the element open when reading stopped
    assertThat(run.paths()).containsExactly("/t:Collection/t:member", "");
  }

  @Test
  void anEncodingErrorFails() throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("enc"));
    byte[] head =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><t:Collection xmlns:t=\"http://example.org/t\">"
            .getBytes(StandardCharsets.UTF_8);
    byte[] bytes = java.util.Arrays.copyOf(head, head.length + 3);
    bytes[head.length] = (byte) 0xC3;
    bytes[head.length + 1] = (byte) 0x28;
    bytes[head.length + 2] = '<';
    Files.write(dir.resolve("a.xml"), bytes);
    byte[] bundle = TestBundles.standardZip();
    Runs.Run run =
        Runs.run(
            dir,
            List.of("a.xml"),
            bundle,
            Runs.parameters(bundle, TestBundles.ENTRY),
            null,
            tmp.resolve("out-enc"));
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints()).containsExactly("ENCODING_ERROR");
  }

  @Test
  void filesThatCouldNotBeAssessedGiveCantTellWithFileNotAssessable() throws Exception {
    Map<String, String> files = new LinkedHashMap<>();
    files.put("a.xml", VALID);
    files.put("deep.xml", tooManyAttributes());
    files.put("doctype.xml", "<!DOCTYPE t:Collection>" + VALID.substring(VALID.indexOf('\n') + 1));
    Runs.Run run = Runs.standard(tmp, files);
    assertThat(run.test().outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.test().reason()).isEqualTo(ResultReason.INCONCLUSIVE);
    assertThat(run.result().limitations()).containsExactly("FILE_NOT_ASSESSABLE");
    assertThat(run.count("notAssessable")).isEqualTo(2);
    assertThat(run.constraints()).containsExactly("LIMIT_EXCEEDED", "DTD_NOT_ALLOWED");
    assertThat(Runs.string(Runs.member(run.groups().get(0), "message")))
        .isEqualTo("A reading limit is exceeded: attributes on one element above 100.");
  }

  @Test
  void aListedFileThatCannotBeReadIsNotAssessable() throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("missing"));
    byte[] bundle = TestBundles.standardZip();
    Runs.Run run =
        Runs.run(
            dir,
            List.of("gone.xml"),
            bundle,
            Runs.parameters(bundle, TestBundles.ENTRY),
            null,
            tmp.resolve("out-missing"));
    assertThat(run.test().outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.constraints()).containsExactly("FILE_UNREADABLE");
    JsonObject occurrence =
        (JsonObject)
            ((JsonArray) Runs.member(run.groups().get(0), "occurrences")).elements().get(0);
    assertThat(occurrence.members().keySet()).containsExactly("file");
  }

  @Test
  void errorsBeforeAFileProblemMakeTheFileInvalidAndBothAreListed() throws Exception {
    String doc =
        "<t:Collection xmlns:t=\"http://example.org/t\" xmlns:gml=\"http://www.opengis.net/gml/3.2\">"
            + "<t:member>"
            + invalidCount("F1")
            + "</t:member>"
            + "<a>".repeat(100)
            + "</a>".repeat(100)
            + "</t:Collection>";
    Runs.Run run = Runs.standard(tmp, doc);
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints())
        .containsExactly(
            "cvc-datatype-valid.1.2.1",
            "cvc-type.3.1.3",
            "cvc-complex-type.2.4.a",
            "LIMIT_EXCEEDED");
    assertThat(Runs.string(Runs.member(fileLine(run, "a.xml"), "outcome"))).isEqualTo("invalid");
    assertThat(Runs.string(Runs.member(fileLine(run, "a.xml"), "problem")))
        .isEqualTo("LIMIT_EXCEEDED");
  }

  @Test
  void aWellFormedFileWithoutGmlIsValidatedToo() throws Exception {
    Runs.Run ok =
        Runs.standard(tmp, "<t:Collection xmlns:t=\"http://example.org/t\"></t:Collection>");
    assertThat(ok.test().outcome()).isEqualTo(Outcome.PASSED);
    Runs.Run bad =
        Runs.standard(tmp, "<t:Collection xmlns:t=\"http://example.org/t\">x</t:Collection>");
    assertThat(bad.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(bad.constraints()).containsExactly("cvc-complex-type.2.3");
  }

  @Test
  void anElementFromAnUndeclaredNamespaceIsAValidationError() throws Exception {
    Runs.Run root = Runs.standard(tmp, "<x:Other xmlns:x=\"urn:other\"/>");
    assertThat(root.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(root.constraints()).containsExactly("cvc-elt.1.a");
    Runs.Run inner =
        Runs.standard(
            tmp,
            TestBundles.collection(TestBundles.feature("F1", "<x:odd xmlns:x=\"urn:other\"/>")));
    assertThat(inner.constraints()).containsExactly("cvc-complex-type.2.4.a");
  }

  @Test
  void anUnknownXsiTypeIsAValidationErrorWithTheTypeNameMasked() throws Exception {
    String doc =
        TestBundles.collection(
            "<t:Feature gml:id=\"F1\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
                + " xsi:type=\"t:NoSuchTypeXyz\"><t:required>x</t:required></t:Feature>");
    Runs.Run run = Runs.standard(tmp, doc);
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints()).contains("cvc-elt.4.2");
    assertThat(run.evidence()).doesNotContain("NoSuchTypeXyz");
  }

  @Test
  void theSameGmlIdTwiceIsTheValidatorsIdUniquenessError() throws Exception {
    Runs.Run run =
        Runs.standard(
            tmp, TestBundles.collection(TestBundles.feature("Dup"), TestBundles.feature("Dup")));
    assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
    assertThat(run.constraints()).containsExactly("cvc-id.2", "cvc-attribute.3");
    assertThat(Runs.string(Runs.member(run.groups().get(0), "message")))
        .isEqualTo("cvc-id.2: There are multiple occurrences of ID value '{value}'.");
    // the path still anchors at the element's own (valid) gml:id
    assertThat(run.paths()).containsExactly("t:Feature[@gml:id='Dup']", "t:Feature[@gml:id='Dup']");
  }

  @Test
  void anInvalidGmlIdIsTheValidatorsErrorAndNoAnchor() throws Exception {
    String doc =
        TestBundles.collection(
            "<t:Feature gml:id=\"1bad\"><t:part gml:id=\"P1\"><t:value>x</t:value></t:part>"
                + "</t:Feature>");
    Runs.Run run = Runs.standard(tmp, doc);
    assertThat(run.constraints())
        .containsExactly(
            "cvc-datatype-valid.1.2.1",
            "cvc-attribute.3",
            "cvc-datatype-valid.1.2.1",
            "cvc-type.3.1.3",
            "cvc-complex-type.2.4.b");
    assertThat(run.paths())
        .containsExactly(
            "/t:Collection/t:member/t:Feature",
            "/t:Collection/t:member/t:Feature",
            "t:part[@gml:id='P1']/t:value",
            "t:part[@gml:id='P1']/t:value",
            "/t:Collection/t:member/t:Feature");
  }

  @Test
  void aMissingElementKeepsItsMessageUnchanged() throws Exception {
    Runs.Run run =
        Runs.standard(tmp, TestBundles.collection("<t:Feature gml:id=\"F1\"></t:Feature>"));
    assertThat(Runs.string(Runs.member(run.groups().get(0), "message")))
        .isEqualTo(
            "cvc-complex-type.2.4.b: The content of element 't:Feature' is not complete. One of"
                + " '{\"http://example.org/t\":code, \"http://example.org/t\":kind,"
                + " \"http://example.org/t\":count, \"http://example.org/t\":part,"
                + " \"http://example.org/t\":required}' is expected.");
  }

  @Test
  void validatorWarningsAreCountedAndNeverBecomeFindings() throws Exception {
    byte[] bundle = TestBundles.standardZip();
    SchemaSet.Compiled compiled =
        SchemaSet.compile(
            java.util.Objects.requireNonNull(SchemaBundle.read(bundle).bundle()),
            List.of(TestBundles.ENTRY));
    Findings findings = new Findings(10, 10);
    FileValidation validation =
        new FileValidation(
            java.util.Objects.requireNonNull(compiled.schema()), findings, 0, "a.xml");
    validation.errorHandler().warning(new org.xml.sax.SAXParseException("w", null));
    validation.errorHandler().warning(new org.xml.sax.SAXParseException("w", null));
    validation.endDocument();
    assertThat(validation.warnings()).isEqualTo(2);
    assertThat(validation.errors()).isZero();
    assertThat(findings.groups()).isEmpty();
  }

  @Test
  void schemaLocationsInTheDataAreNeverAccessed() throws Exception {
    AtomicInteger requests = new AtomicInteger();
    String otherSchema =
        "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"><xs:element name=\"Free\"/>"
            + "</xs:schema>";
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.incrementAndGet();
          byte[] body = otherSchema.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
    try {
      Path local = tmp.resolve("local-schema.xsd");
      Files.writeString(local, otherSchema, StandardCharsets.UTF_8);
      String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/schema.xsd";
      String byHttp =
          "<Free xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
              + " xsi:noNamespaceSchemaLocation=\""
              + url
              + "\"/>";
      String byFile =
          "<Free xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
              + " xsi:noNamespaceSchemaLocation=\""
              + local.toUri()
              + "\"/>";
      String byPair =
          "<t:Collection xmlns:t=\"http://example.org/t\""
              + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
              + " xsi:schemaLocation=\"urn:free "
              + url
              + " http://example.org/t "
              + local.toUri()
              + "\"><Free/></t:Collection>";
      Runs.Run run =
          Runs.standard(tmp, Map.of("http.xml", byHttp, "file.xml", byFile, "pair.xml", byPair));
      assertThat(requests.get()).isZero();
      // had either schema been loaded, Free would be declared
      assertThat(run.test().outcome()).isEqualTo(Outcome.FAILED);
      assertThat(run.constraints()).containsExactly("cvc-elt.1.a", "cvc-complex-type.2.4.a");
    } finally {
      server.stop(0);
    }
  }

  @Test
  void anInterruptedThreadStopsTheCheck() {
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> Runs.standard(tmp, VALID)).isInstanceOf(InterruptedException.class);
    } finally {
      Thread.interrupted();
    }
  }
}
