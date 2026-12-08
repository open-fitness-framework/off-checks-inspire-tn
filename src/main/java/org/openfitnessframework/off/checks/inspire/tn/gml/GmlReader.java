package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.engine.spi.CheckContext;

/**
 * Reads the GML files of a snapshot in hardened, streaming passes. No check parses GML on its own.
 *
 * <p>The first pass ({@link #read}) reads every listed file and gives the file outcomes, the
 * reading problems and the lean index of a {@link GmlSnapshot}. The second pass ({@link #stream})
 * reads one file again, if it was read in the first pass ({@link FileOutcome#READ} or {@link
 * FileOutcome#INCOMPLETE}), and hands on its objects, identifiers, references and void properties
 * as they are read; nothing of them is kept. A file's outcome is that of the first pass.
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

  /**
   * Receives the objects, identifiers, references and void properties of one file in the second
   * pass, in document order of their start tags (an identifier when its element ends, a void
   * property defined by {@code nilReason} when its element ends).
   */
  public interface Sink {

    /**
     * An object starts.
     *
     * @param object the object
     */
    default void object(GmlObject object) {}

    /**
     * An identifier of an object.
     *
     * @param identifier the identifier
     */
    default void identifier(Identifier identifier) {}

    /**
     * A reference.
     *
     * @param reference the reference
     * @param outer the element name of the nearest enclosing object, the element itself excluded,
     *     or {@code null}
     * @param onVoidProperty whether the element that carries it is a void property
     */
    default void reference(Reference reference, @Nullable QName outer, boolean onVoidProperty) {}

    /**
     * A void property.
     *
     * @param property the void property
     * @param outer the element name of the nearest enclosing object, the element itself excluded,
     *     or {@code null}
     */
    default void voidProperty(VoidProperty property, @Nullable QName outer) {}
  }

  /** Further events of the first pass, file by file: for example the node points of PROJ-8. */
  public interface Companion {

    /**
     * A file is about to be read.
     *
     * @param file the file's number in reading order
     * @param path its snapshot-relative path
     * @param firstObject the number of its first object
     * @return the receiver of its events, or {@code null} for none
     */
    @Nullable FilePass file(int file, String path, int firstObject);
  }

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
   * The first pass: reads the files of a snapshot, each once, in order. Every file gets exactly one
   * outcome.
   *
   * @param files the files
   * @return the result
   * @throws InterruptedException if the thread was interrupted (never a reading problem); the
   *     interrupt status is cleared
   */
  public GmlSnapshot read(SnapshotFiles files) throws InterruptedException {
    return read(files, null);
  }

  /**
   * The first pass, with further receivers of the same events.
   *
   * @param files the files
   * @param companion the further receivers, or {@code null}
   * @return the result
   * @throws InterruptedException if the thread was interrupted (never a reading problem); the
   *     interrupt status is cleared
   */
  public GmlSnapshot read(SnapshotFiles files, @Nullable Companion companion)
      throws InterruptedException {
    GmlSnapshot index = new GmlSnapshot(files, rules);
    FileParser parser = new FileParser(index.collector(), rules, new HardenedXml(opener));
    for (String path : files.paths()) {
      if (Thread.interrupted()) {
        throw new InterruptedException("reading was interrupted");
      }
      int file = index.startFile(path);
      int first = index.objectCount();
      FilePass pass = companion == null ? null : companion.file(file, path, first);
      FileOutcome outcome = parser.parse(first, path, files, pass);
      index.endFile(file, outcome);
      if (pass != null) {
        pass.ended(outcome);
      }
    }
    return index.seal();
  }

  /**
   * The second pass over one file: hands on its objects, identifiers, references and void
   * properties in document order. Files that the first pass did not read ({@link
   * FileOutcome#NOT_READ}, {@link FileOutcome#NOT_GML_32}) give nothing; a file read incompletely
   * gives what lies before the point where reading stopped.
   *
   * @param snapshot the result of the first pass with this reader's rules
   * @param file the file's number in reading order
   * @param sink the receiver
   * @throws InterruptedException if the thread was interrupted; the interrupt status is cleared
   */
  public void stream(GmlSnapshot snapshot, int file, Sink sink) throws InterruptedException {
    FileResult result = snapshot.files().get(file);
    if (result.outcome() != FileOutcome.READ && result.outcome() != FileOutcome.INCOMPLETE) {
      return;
    }
    Emitter emitter = new Emitter(snapshot, file, sink);
    new FileParser(emitter, snapshot.rules(), new HardenedXml(opener))
        .parse(snapshot.firstObject(file), result.path(), snapshot.snapshotFiles(), null);
    emitter.flush();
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
