package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import org.openfitnessframework.off.engine.spi.CheckContext;

/**
 * Reads the GML files of a snapshot in one hardened, streaming pass and indexes what the checks
 * need. No check parses GML on its own.
 *
 * <p>Hardening: a {@code DOCTYPE} is refused, nothing external is ever accessed ({@code
 * xsi:schemaLocation} is an ordinary attribute, {@code xi:include} an ordinary element), any
 * encoding the JDK supports is accepted, and the fixed {@link Limit}s apply. References are
 * classified, never resolved. Messages never contain element text or attribute values other than
 * {@code gml:id}.
 *
 * <p>Instances are immutable and thread-safe; one {@link #read} call uses one thread.
 */
public final class GmlReader {

  /** Opens a resolved file of a snapshot; a seam for tests. */
  interface Opener {
    InputStream open(SnapshotFiles files, Path file) throws IOException;
  }

  private final List<IdentifierRule> rules;
  private final Opener opener;

  GmlReader(List<IdentifierRule> rules, Opener opener) {
    this.rules = List.copyOf(rules);
    this.opener = Objects.requireNonNull(opener, "opener");
  }

  /**
   * A reader without composite identifier rules; {@code gml:identifier} is always indexed.
   *
   * @return the reader
   */
  public static GmlReader create() {
    return withRules(List.of());
  }

  /**
   * A reader with composite identifier rules.
   *
   * @param rules the rules, in the order their counts are reported
   * @return the reader
   */
  public static GmlReader withRules(List<IdentifierRule> rules) {
    return new GmlReader(rules, SnapshotFiles::open);
  }

  /**
   * The composite identifier rules.
   *
   * @return the rules
   */
  public List<IdentifierRule> rules() {
    return rules;
  }

  /**
   * Reads the snapshot of a check.
   *
   * @param context the check context
   * @return the result
   * @throws InterruptedException if the thread was interrupted (never a reading problem)
   */
  public GmlSnapshot read(CheckContext context) throws InterruptedException {
    return read(SnapshotFiles.of(context));
  }

  /**
   * Reads the files of a snapshot, each once, in order. Every file gets exactly one outcome.
   *
   * @param files the files
   * @return the result
   * @throws InterruptedException if the thread was interrupted (never a reading problem); the
   *     interrupt status is cleared
   */
  public GmlSnapshot read(SnapshotFiles files) throws InterruptedException {
    GmlSnapshot index = new GmlSnapshot(files, rules);
    FileParser parser = new FileParser(index, rules, factory());
    for (String path : files.paths()) {
      if (Thread.interrupted()) {
        throw new InterruptedException("reading was interrupted");
      }
      int file = index.startFile(path);
      Path resolved = files.resolve(path);
      InputStream in = null;
      if (resolved != null) {
        try {
          in = opener.open(files, resolved);
        } catch (ClosedByInterruptException | InterruptedIOException e) {
          Thread.interrupted();
          throw new InterruptedException("reading was interrupted");
        } catch (IOException e) {
          in = null;
        }
      }
      if (in == null) {
        index.addProblem(ReadingProblem.of(ProblemCode.FILE_UNREADABLE, path, 0, 0));
        index.endFile(file, FileOutcome.NOT_READ);
        continue;
      }
      index.endFile(file, parser.parse(file, path, in));
    }
    return index.seal();
  }

  /** The JDK's own StAX factory, without DTDs, external entities or external access. */
  static XMLInputFactory factory() {
    XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
    factory.setProperty(XMLInputFactory.IS_COALESCING, false);
    factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    // the guarded stream enforces the limits of this reader; the JDK's own must not differ
    factory.setProperty("jdk.xml.maxXMLNameLimit", "0");
    factory.setProperty("jdk.xml.elementAttributeLimit", "0");
    factory.setProperty("jdk.xml.maxElementDepth", "0");
    factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
      throw new XMLStreamException("external access refused");
    });
    return factory;
  }
}
