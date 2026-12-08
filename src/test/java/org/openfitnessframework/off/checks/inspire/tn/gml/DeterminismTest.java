package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.namespace.QName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AC-23 to AC-25: determinism, no values in messages, interruption. */
class DeterminismTest {

  @TempDir Path dir;

  private static final String TEXT_MARKER = "element text marker";
  private static final String VALUE_MARKER = "attribute value marker";

  private SnapshotFiles mixedSnapshot() {
    String good =
        Snapshots.collection(
            "<wfs:member><tn:A gml:id=\"a\"><gml:identifier codeSpace=\"cs\">id-a</gml:identifier>"
                + "<base:inspireId><base:namespace>NS</base:namespace><base:localId>"
                + TEXT_MARKER
                + "</base:localId></base:inspireId>"
                + "<tn:r xlink:href=\"#b\"/><tn:v nilReason=\"unknown\"/></tn:A></wfs:member>"
                + "<wfs:member><tn:A gml:id=\"a\" tn:x=\""
                + VALUE_MARKER
                + "\"/></wfs:member><wfs:member><tn:A gml:id=\"9\"/></wfs:member>");
    return Snapshots.in(dir)
        .file("b/good.gml", good)
        .file(
            "a/broken.gml",
            "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\" gml:id=\"r\"><b>" + TEXT_MARKER)
        .file("c/limit.gml", "<a t=\"" + VALUE_MARKER + "\" " + "x".repeat(1001) + "=\"1\"/>")
        .file("d/plain.xml", "<a>" + TEXT_MARKER + "</a>")
        .file("e/encoding.gml", new byte[] {'<', 'a', '>', (byte) 0xFF, '<', '/', 'a', '>'})
        .file("f/dtd.gml", "<!DOCTYPE a [<!ENTITY e \"" + TEXT_MARKER + "\">]><a>&e;</a>")
        .directory(
            List.of(
                "b/good.gml",
                "a/broken.gml",
                "c/limit.gml",
                "d/plain.xml",
                "e/encoding.gml",
                "f/dtd.gml",
                "missing.gml"));
  }

  private static final IdentifierRule RULE =
      IdentifierRule.of(
          new QName("urn:x-test:base", "inspireId"),
          List.of(
              new QName("urn:x-test:base", "namespace"), new QName("urn:x-test:base", "localId")),
          "{namespace}/{localId}");

  private static List<Object> everything(Streamed r) {
    List<Object> all = new ArrayList<>();
    all.add(r.files());
    all.add(r.problems());
    all.add(new ArrayList<>(r.objects()));
    all.add(new ArrayList<>(r.identifiers()));
    all.add(new ArrayList<>(r.references()));
    all.add(new ArrayList<>(r.voidProperties()));
    all.add(r.idsInSeveralFiles());
    all.add(r.identifiersHeldBySeveralObjects());
    all.add(r.ruleMatches(0));
    all.add(r.ruleIncomplete(0));
    for (ProblemCode code : ProblemCode.values()) {
      all.add(r.problemCount(code));
    }
    return all;
  }

  @Test
  void theSameSnapshotGivesTheSameResultInAnyLocaleAndThread() throws Exception {
    SnapshotFiles files = mixedSnapshot();
    List<Object> first = everything(Streamed.read(GmlReader.withRules(List.of(RULE)), files));
    Locale before = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));
      AtomicReference<List<Object>> other = new AtomicReference<>();
      Thread t =
          new Thread(() -> {
            try {
              other.set(everything(Streamed.read(GmlReader.withRules(List.of(RULE)), files)));
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          });
      t.start();
      t.join();
      assertThat(other.get()).isEqualTo(first);
    } finally {
      Locale.setDefault(before);
    }
    assertThat(everything(Streamed.read(GmlReader.withRules(List.of(RULE)), files)))
        .isEqualTo(first);
  }

  @Test
  void messagesContainNoElementTextAndNoAttributeValues() throws Exception {
    Streamed result = Streamed.read(GmlReader.withRules(List.of(RULE)), mixedSnapshot());
    assertThat(result.problems()).hasSizeGreaterThanOrEqualTo(7);
    for (ReadingProblem p : result.problems()) {
      assertThat(p.message())
          .doesNotContain(TEXT_MARKER)
          .doesNotContain(VALUE_MARKER)
          .doesNotContain("cs")
          .doesNotContain("unknown")
          .doesNotContain("Message:")
          .startsWith(p.code().name() + " in " + p.file());
    }
    assertThat(result.problems())
        .extracting(ReadingProblem::code)
        .contains(
            ProblemCode.XML_NOT_WELL_FORMED,
            ProblemCode.LIMIT_EXCEEDED,
            ProblemCode.NOT_GML_32,
            ProblemCode.ENCODING_ERROR,
            ProblemCode.DTD_NOT_ALLOWED,
            ProblemCode.FILE_UNREADABLE,
            ProblemCode.INVALID_GML_ID,
            ProblemCode.DUPLICATE_GML_ID);
  }

  /** An endless, well-formed stream of members. */
  private static InputStream endless() {
    byte[] head =
        "<a xmlns:gml=\"http://www.opengis.net/gml/3.2\">".getBytes(StandardCharsets.UTF_8);
    byte[] member = "<m><o gml:id=\"x\"/></m>\n".getBytes(StandardCharsets.UTF_8);
    return new InputStream() {
      private long position;

      @Override
      public int read() {
        byte[] one = new byte[1];
        read(one, 0, 1);
        return one[0] & 0xFF;
      }

      @Override
      public int read(byte[] b, int off, int len) {
        for (int i = 0; i < len; i++) {
          long p = position++;
          b[off + i] =
              p < head.length ? head[(int) p] : member[(int) ((p - head.length) % member.length)];
        }
        return len;
      }
    };
  }

  @Test
  void stopsWithinFiveSecondsOfAnInterrupt() throws Exception {
    Files.writeString(dir.resolve("big.gml"), "<a/>");
    GmlReader reader = new GmlReader(List.of(), (files, file) -> endless());
    CountDownLatch started = new CountDownLatch(1);
    AtomicReference<Throwable> outcome = new AtomicReference<>();
    Thread t =
        new Thread(() -> {
          started.countDown();
          try {
            Streamed.read(reader, SnapshotFiles.of(dir, List.of("big.gml")));
            outcome.set(new AssertionError("finished"));
          } catch (Throwable e) {
            outcome.set(e);
          }
        });
    t.start();
    started.await();
    Thread.sleep(300);
    long interruptedAt = System.nanoTime();
    t.interrupt();
    t.join(5000);
    assertThat(t.isAlive()).isFalse();
    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - interruptedAt)).isLessThan(5000);
    assertThat(outcome.get()).isInstanceOf(InterruptedException.class);
  }

  @Test
  void anInterruptBeforeReadingIsAnInterruption() throws Exception {
    SnapshotFiles files = Snapshots.in(dir).file("a.gml", "<a/>").directory();
    Thread.currentThread().interrupt();
    try {
      Streamed.read(GmlReader.create(), files);
      throw new AssertionError("not interrupted");
    } catch (InterruptedException e) {
      assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }
  }

  @Test
  void anInterruptDuringOpeningOrTheFirstBytesIsAnInterruption() throws Exception {
    SnapshotFiles files = Snapshots.in(dir).file("a.gml", "<a/>").directory();
    GmlReader opening =
        new GmlReader(
            List.of(),
            (f, file) -> {
              throw new java.nio.channels.ClosedByInterruptException();
            });
    assertInterrupted(opening, files);
    GmlReader firstBytes =
        new GmlReader(
            List.of(),
            (f, file) ->
                new InputStream() {
                  @Override
                  public int read() throws IOException {
                    throw new java.io.InterruptedIOException();
                  }

                  @Override
                  public int read(byte[] b, int off, int len) throws IOException {
                    throw new java.io.InterruptedIOException();
                  }
                });
    assertInterrupted(firstBytes, files);
    GmlReader later =
        new GmlReader(
            List.of(),
            (f, file) ->
                new InputStream() {
                  private int calls;

                  @Override
                  public int read() throws IOException {
                    throw new java.io.InterruptedIOException();
                  }

                  @Override
                  public int read(byte[] b, int off, int len) throws IOException {
                    calls++;
                    if (calls == 1) {
                      b[off] = '<';
                      b[off + 1] = 'a';
                      b[off + 2] = '>';
                      return 3;
                    }
                    if (calls == 2) {
                      return -1; // ends the look at the first bytes
                    }
                    throw new java.nio.channels.ClosedByInterruptException();
                  }
                });
    assertInterrupted(later, files);
  }

  private static void assertInterrupted(GmlReader reader, SnapshotFiles files) {
    try {
      Streamed.read(reader, files);
      throw new AssertionError("not interrupted");
    } catch (InterruptedException e) {
      assertThat(e).hasMessage("reading was interrupted");
    }
  }
}
