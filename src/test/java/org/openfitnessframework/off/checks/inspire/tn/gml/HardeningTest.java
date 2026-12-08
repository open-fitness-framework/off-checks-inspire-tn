package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-5 and AC-6: no DTD, nothing external. */
class HardeningTest {

  @TempDir Path dir;

  private HttpServer server;
  private final AtomicInteger requests = new AtomicInteger();
  private String base = "";

  @BeforeEach
  void startServer() throws Exception {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.incrementAndGet();
          byte[] body =
              "<!ENTITY x 'expanded'><x xmlns:gml='http://www.opengis.net/gml/3.2' gml:id='fetched'/>"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
    base = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private Streamed read(String content, List<Path> opened) throws Exception {
    Snapshots.in(dir.resolve("snapshot")).file("data.gml", content).directory();
    GmlReader reader =
        new GmlReader(
            List.of(),
            (files, file) -> {
              opened.add(file);
              return files.open(file);
            });
    return Streamed.read(reader, SnapshotFiles.of(dir.resolve("snapshot"), List.of("data.gml")));
  }

  @Test
  void refusesAnInternalSubsetWithoutExpandingEntities() throws Exception {
    Streamed result =
        Streamed.read(
            GmlReader.create(),
            SnapshotFiles.of(Fixtures.dir("hostile"), List.of("doctype-internal.gml")));
    assertThat(result.files())
        .extracting(FileResult::outcome)
        .containsExactly(FileOutcome.NOT_READ);
    assertThat(result.problems())
        .extracting(ReadingProblem::code, ReadingProblem::line, ReadingProblem::column)
        .containsExactly(tuple(ProblemCode.DTD_NOT_ALLOWED, 2, 1));
    assertThat(result.objects()).isEmpty();
  }

  @Test
  void refusesAnExternalDtdWithoutRequestingIt() throws Exception {
    Path outside = Files.writeString(dir.resolve("outside.dtd"), "<!ENTITY x 'expanded'>");
    for (String doctype :
        new String[] {
          "<!DOCTYPE a SYSTEM \"" + base + "/a.dtd\">",
          "<!DOCTYPE a PUBLIC \"-//X//EN\" \"" + base + "/a.dtd\">",
          "<!DOCTYPE a SYSTEM \"" + outside.toUri() + "\">",
          "<!DOCTYPE a>",
        }) {
      List<Path> opened = new ArrayList<>();
      Streamed result =
          read(
              "<?xml version=\"1.0\"?>\n"
                  + doctype
                  + "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\" gml:id=\"a\">&x;</a>",
              opened);
      assertThat(result.problems())
          .extracting(ReadingProblem::code, ReadingProblem::line, ReadingProblem::column)
          .containsExactly(tuple(ProblemCode.DTD_NOT_ALLOWED, 2, 1));
      assertThat(result.files())
          .extracting(FileResult::outcome)
          .containsExactly(FileOutcome.NOT_READ);
      assertThat(opened).containsExactly(dir.resolve("snapshot/data.gml"));
    }
    assertThat(requests).hasValue(0);
  }

  @Test
  void neverAccessesSchemaLocationsOrIncludes() throws Exception {
    Path outside =
        Files.writeString(
            dir.resolve("secret.gml"),
            "<s xmlns:gml='http://www.opengis.net/gml/3.2' gml:id='secret'/>");
    String content =
        "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\""
            + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
            + " xmlns:xi=\"http://www.w3.org/2001/XInclude\" gml:id=\"a\""
            + " xsi:schemaLocation=\"urn:x "
            + base
            + "/schema.xsd urn:y "
            + outside.toUri()
            + "\" xsi:noNamespaceSchemaLocation=\""
            + base
            + "/nons.xsd\">"
            + "<xi:include href=\""
            + base
            + "/include.xml\" parse=\"xml\"/>"
            + "<xi:include href=\""
            + outside.toUri()
            + "\"/>"
            + "<xi:include href=\"../secret.gml\" gml:id=\"inc\"/>"
            + "</a>";
    List<Path> opened = new ArrayList<>();
    Streamed result = read(content, opened);
    assertThat(result.files()).extracting(FileResult::outcome).containsExactly(FileOutcome.READ);
    assertThat(result.problems()).isEmpty();
    assertThat(result.objects())
        .extracting(GmlObject::gmlId, o -> o.element().getLocalPart())
        .containsExactly(tuple("a", "a"), tuple("inc", "include"));
    assertThat(result.references()).isEmpty();
    assertThat(requests).hasValue(0);
    // once per reading pass (PROJ-14)
    assertThat(opened)
        .containsExactly(dir.resolve("snapshot/data.gml"), dir.resolve("snapshot/data.gml"));
  }

  @Test
  void usesTheJdkFactoryWithoutDtdsAndExternalAccess() {
    XMLInputFactory factory = GmlReader.factory();
    assertThat(factory.getClass().getName()).startsWith("com.sun.xml.internal.stream.");
    assertThat(factory.getProperty(XMLInputFactory.SUPPORT_DTD)).isEqualTo(false);
    assertThat(factory.getProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES))
        .isEqualTo(false);
    assertThat(factory.getProperty(XMLConstants.ACCESS_EXTERNAL_DTD)).isEqualTo("");
    assertThat(factory.getXMLResolver()).isNotNull();
  }
}
