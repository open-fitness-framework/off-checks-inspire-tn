package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;

/**
 * AC-4, AC-6, AC-7, AC-13, EC-1, EC-5: the bundle and the schema set. An unusable bundle is never
 * the data's fault: {@code earl:cantTell} with reason {@code EXECUTION_ERROR}, the code as the only
 * limitation, no file validated, and the evidence names the problem.
 */
class BundleProblemsTest {

  @TempDir Path tmp;

  private static final Map<String, String> VALID =
      Map.of("a.xml", TestBundles.collection(TestBundles.feature("F1")));

  private Runs.Run run(byte[] bundle, String... entrySchemas) throws Exception {
    return Runs.files(tmp, VALID, bundle, null, entrySchemas);
  }

  private static JsonObject problem(Runs.Run run) {
    return (JsonObject) Runs.member(run.json(), "problem");
  }

  private static void assertInvalid(Runs.Run run, String detail) {
    assertThat(run.test().outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.test().reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(run.result().limitations()).containsExactly("SCHEMA_BUNDLE_INVALID");
    assertThat(Runs.string(Runs.member(problem(run), "code"))).isEqualTo("SCHEMA_BUNDLE_INVALID");
    assertThat(Runs.string(Runs.member(problem(run), "detail"))).isEqualTo(detail);
    assertThat(run.count("files")).isZero();
  }

  @Test
  void theStandardBundleCompilesAndTheFilePasses() throws Exception {
    Runs.Run run = run(TestBundles.standardZip(), TestBundles.ENTRY);
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
    assertThat(run.result().limitations()).isEmpty();
    assertThat(run.json().members()).doesNotContainKey("problem");
  }

  @Test
  void aBundleThatIsNotAvailableIsUnavailableAndNoFileIsValidated() throws Exception {
    Runs.Run run = Runs.files(tmp, VALID, null, null, TestBundles.ENTRY);
    assertThat(run.test().outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.test().reason()).isEqualTo(ResultReason.EXECUTION_ERROR);
    assertThat(run.result().limitations()).containsExactly("SCHEMA_BUNDLE_UNAVAILABLE");
    assertThat(run.result().evidence()).hasSize(1);
    assertThat(Runs.string(Runs.member(problem(run), "code")))
        .isEqualTo("SCHEMA_BUNDLE_UNAVAILABLE");
    assertThat(Runs.string(Runs.member(problem(run), "detail")))
        .isEqualTo("ARTIFACT_NOT_AVAILABLE");
    assertThat(run.count("files")).isZero();
    JsonObject details = run.result().details();
    assertThat(details == null || details.members().isEmpty()).isTrue();
  }

  @Test
  void bytesThatAreNotAZipAreInvalid() throws Exception {
    assertInvalid(
        run("not a zip".getBytes(java.nio.charset.StandardCharsets.UTF_8), TestBundles.ENTRY),
        "NOT_A_ZIP");
  }

  @Test
  void aBundleBreakingAnArchiveLimitIsInvalidAndNamesTheEntry() throws Exception {
    Map<String, String> entries = new LinkedHashMap<>(TestBundles.standard());
    entries.put("example.org/../evil.xsd", "<x/>");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "ENTRY_NAME_NOT_ALLOWED");
    assertThat(Runs.string(Runs.member(problem(run), "entry")))
        .isEqualTo("example.org/../evil.xsd");
  }

  @Test
  void anEntrySchemaThatIsNotInTheBundleIsInvalidAndNamesTheUrl() throws Exception {
    String missing = "https://example.org/schemas/t/1.0/missing.xsd";
    Runs.Run run = run(TestBundles.standardZip(), TestBundles.ENTRY, missing);
    assertInvalid(run, "SCHEMA_MISSING");
    assertThat(Runs.string(Runs.member(problem(run), "url"))).isEqualTo(missing);
  }

  @Test
  void anEntrySchemaThatIsNotAnHttpUrlIsMissing() throws Exception {
    Runs.Run run = run(TestBundles.standardZip(), "file:///etc/schema.xsd");
    assertInvalid(run, "SCHEMA_MISSING");
    assertThat(Runs.string(Runs.member(problem(run), "url"))).isEqualTo("file:///etc/schema.xsd");
  }

  @Test
  void anImportThatIsNotInTheBundleIsInvalidAndNamesTheResolvedUrl() throws Exception {
    Map<String, String> entries = TestBundles.standard();
    entries.remove(TestBundles.GML_KEY);
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "SCHEMA_MISSING");
    assertThat(Runs.string(Runs.member(problem(run), "url")))
        .isEqualTo("https://example.org/schemas/gml/mini-gml.xsd");
  }

  @Test
  void anIncludeThatIsNotInTheBundleIsInvalid() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport(
            TestBundles.IMPORT_RELATIVE + "<xs:include schemaLocation=\"part.xsd\"/>");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "SCHEMA_MISSING");
    assertThat(Runs.string(Runs.member(problem(run), "url")))
        .isEqualTo("https://example.org/schemas/t/1.0/part.xsd");
  }

  @Test
  void anIncludeFromTheBundleIsLoaded() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport(
            TestBundles.IMPORT_RELATIVE + "<xs:include schemaLocation=\"part.xsd\"/>");
    entries.put(
        "example.org/schemas/t/1.0/part.xsd",
        "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\""
            + " targetNamespace=\"http://example.org/t\"><xs:element name=\"extra\""
            + " type=\"xs:string\"/></xs:schema>");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void httpAndHttpsReachTheSameEntryWhichIsLoadedOnce() throws Exception {
    // the entry schema by http, its import by https, the mini GML schema also as an entry schema
    Map<String, String> entries =
        TestBundles.withImport(
            "<xs:import namespace=\"http://www.opengis.net/gml/3.2\""
                + " schemaLocation=\"https://EXAMPLE.org/schemas/gml/mini-gml.xsd\"/>");
    Runs.Run run =
        run(
            TestBundles.zip(entries),
            "http://example.org/schemas/t/1.0/t.xsd",
            "http://example.org/schemas/gml/mini-gml.xsd");
    assertThat(run.test().outcome()).as(run.evidence()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void theSameEntrySchemaTwiceIsLoadedOnce() throws Exception {
    Runs.Run run =
        run(
            TestBundles.standardZip(),
            "https://example.org/schemas/t/1.0/t.xsd",
            "http://example.org/schemas/t/1.0/t.xsd");
    assertThat(run.test().outcome()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void anImportWithoutLocationIsAcceptedIfAnotherSchemaDeclaresTheNamespace() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport("<xs:import namespace=\"http://www.opengis.net/gml/3.2\"/>");
    Runs.Run run =
        run(
            TestBundles.zip(entries),
            "https://example.org/schemas/gml/mini-gml.xsd",
            TestBundles.ENTRY);
    assertThat(run.test().outcome()).as(run.evidence()).isEqualTo(Outcome.PASSED);
  }

  @Test
  void anImportWithoutLocationOfANamespaceNoSchemaDeclaresIsInvalid() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport(
            TestBundles.IMPORT_RELATIVE + "<xs:import namespace=\"urn:nowhere\"/>");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "NAMESPACE_NOT_DECLARED");
    assertThat(Runs.string(Runs.member(problem(run), "namespace"))).isEqualTo("urn:nowhere");
  }

  @Test
  void anImportWithoutLocationAndWithoutNamespaceChangesNothing() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport(TestBundles.IMPORT_RELATIVE + "<xs:import/>");
    assertThat(run(TestBundles.zip(entries), TestBundles.ENTRY).test().outcome())
        .isEqualTo(Outcome.PASSED);
  }

  @Test
  void aSchemaSetThatDoesNotCompileIsInvalidWithTheConstraintAndPosition() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport(
            TestBundles.IMPORT_RELATIVE
                + "\n<xs:element name=\"broken\" type=\"t:DoesNotExist\"/>");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "SCHEMA_SET_DOES_NOT_COMPILE");
    JsonObject p = problem(run);
    assertThat(Runs.string(Runs.member(p, "constraint"))).isEqualTo("src-resolve");
    assertThat(Runs.string(Runs.member(p, "url"))).isEqualTo(TestBundles.ENTRY);
    assertThat(Runs.number(Runs.member(p, "line"))).isPositive();
    assertThat(Runs.number(Runs.member(p, "column"))).isPositive();
    assertThat(run.evidence()).doesNotContain("DoesNotExist");
  }

  @Test
  void xmlSchema11ConstructsMakeTheSetInvalid() throws Exception {
    Map<String, String> entries =
        TestBundles.withImport(
            TestBundles.IMPORT_RELATIVE
                + "<xs:complexType name=\"Asserted\"><xs:sequence/>"
                + "<xs:assert test=\"true()\"/></xs:complexType>");
    assertInvalid(run(TestBundles.zip(entries), TestBundles.ENTRY), "SCHEMA_SET_DOES_NOT_COMPILE");
  }

  @Test
  void aSchemaWithADoctypeIsInvalid() throws Exception {
    Map<String, String> entries = TestBundles.standard();
    entries.put(
        TestBundles.GML_KEY, "<!DOCTYPE xs:schema [<!ENTITY e \"x\">]>\n" + TestBundles.MINI_GML);
    assertInvalid(run(TestBundles.zip(entries), TestBundles.ENTRY), "SCHEMA_SET_DOES_NOT_COMPILE");
  }

  @Test
  void anEntrySchemaWithADoctypeIsInvalid() throws Exception {
    Map<String, String> entries = TestBundles.standard();
    entries.put(
        TestBundles.ENTRY_KEY, "<!DOCTYPE xs:schema>\n" + entries.get(TestBundles.ENTRY_KEY));
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "SCHEMA_SET_DOES_NOT_COMPILE");
  }

  @Test
  void theDoctypeIsFoundInThePrologOnly() {
    SchemaSet.Root root =
        SchemaSet.root(
            "<?xml version=\"1.0\"?>\n<!DOCTYPE s>\n<s targetNamespace=\"urn:x\"/>"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThat(root.namespace()).isEqualTo("urn:x");
    assertThat(root.doctypeLine()).isEqualTo(2);
    assertThat(
            SchemaSet.root("<s/>".getBytes(java.nio.charset.StandardCharsets.UTF_8)).doctypeLine())
        .isZero();
  }

  @Test
  void aSchemaThatIsNotXmlIsInvalid() throws Exception {
    Map<String, String> entries = TestBundles.standard();
    entries.put(TestBundles.GML_KEY, "this is not a schema");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertThat(run.test().outcome()).isEqualTo(Outcome.CANT_TELL);
    assertThat(run.result().limitations()).containsExactly("SCHEMA_BUNDLE_INVALID");
  }

  @Test
  void anEntrySchemaThatIsNotXmlIsInvalidWithoutPosition() throws Exception {
    Map<String, String> entries = TestBundles.standard();
    entries.put(TestBundles.ENTRY_KEY, "");
    Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
    assertInvalid(run, "SCHEMA_SET_DOES_NOT_COMPILE");
  }

  @Test
  void extraFilesThatNoSchemaNeedsAreIgnored() throws Exception {
    Map<String, String> entries = new LinkedHashMap<>(TestBundles.standard());
    entries.put("example.org/unused/broken.xsd", "not even XML");
    entries.put("example.org/readme.txt", "notes");
    assertThat(run(TestBundles.zip(entries), TestBundles.ENTRY).test().outcome())
        .isEqualTo(Outcome.PASSED);
  }

  @Test
  void theConstraintOfACompileMessageIsItsIdentifierOnly() {
    assertThat(SchemaSet.constraint("src-resolve: Cannot resolve the name 'x'"))
        .isEqualTo("src-resolve");
    assertThat(SchemaSet.constraint("s4s-elt.1: 'x'")).isEqualTo("s4s-elt.1");
    assertThat(SchemaSet.constraint("no colon")).isNull();
    assertThat(SchemaSet.constraint(": empty")).isNull();
    assertThat(SchemaSet.constraint("has space: x")).isNull();
    assertThat(SchemaSet.constraint("Under_score9: x")).isEqualTo("Under_score9");
    assertThat(SchemaSet.constraint(null)).isNull();
  }

  @Test
  void theTargetNamespaceOfASchemaIsReadFromItsRootOnly() {
    assertThat(
            SchemaSet.targetNamespace(
                TestBundles.MINI_GML.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
        .isEqualTo("http://www.opengis.net/gml/3.2");
    assertThat(
            SchemaSet.targetNamespace(
                "<xs:schema xmlns:xs='x'/>".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
        .isNull();
    assertThat(
            SchemaSet.targetNamespace("no xml".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
        .isNull();
    assertThat(SchemaSet.targetNamespace(new byte[0])).isNull();
  }

  @Test
  void compilingStopsWhenTheThreadIsInterrupted() throws Exception {
    SchemaBundle bundle =
        java.util.Objects.requireNonNull(SchemaBundle.read(TestBundles.standardZip()).bundle());
    Thread.currentThread().interrupt();
    try {
      assertThatThrownBy(() -> SchemaSet.compile(bundle, List.of(TestBundles.ENTRY)))
          .isInstanceOf(InterruptedException.class);
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void importsToLocalFilesOrLiveServersAreNeverFollowed() throws Exception {
    java.util.concurrent.atomic.AtomicInteger requests =
        new java.util.concurrent.atomic.AtomicInteger();
    com.sun.net.httpserver.HttpServer server =
        com.sun.net.httpserver.HttpServer.create(
            new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.incrementAndGet();
          byte[] body = TestBundles.MINI_GML.getBytes(java.nio.charset.StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
    try {
      Path local = tmp.resolve("mini-gml.xsd");
      java.nio.file.Files.writeString(local, TestBundles.MINI_GML);
      String http = "http://127.0.0.1:" + server.getAddress().getPort() + "/mini-gml.xsd";
      for (String location : new String[] {local.toUri().toString(), http}) {
        Map<String, String> entries =
            TestBundles.withImport(
                "<xs:import namespace=\"http://www.opengis.net/gml/3.2\" schemaLocation=\""
                    + location
                    + "\"/>");
        entries.remove(TestBundles.GML_KEY);
        Runs.Run run = run(TestBundles.zip(entries), TestBundles.ENTRY);
        assertInvalid(run, "SCHEMA_MISSING");
      }
      assertThat(requests.get()).isZero();
    } finally {
      server.stop(0);
    }
  }
}
