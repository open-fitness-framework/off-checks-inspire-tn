package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.Path;
import java.util.Objects;
import javax.xml.stream.Location;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/**
 * Streams the XML events of one snapshot file through PROJ-4's hardening: the file selection's
 * rules for opening, encoding detection, {@code DOCTYPE} refusal, the fixed {@link Limit}s, start
 * tag positions and interruption. Every check that reads a file goes through here, so that every
 * check reports a file the same way (same {@link FileOutcome}, same {@link ProblemCode}, same
 * location).
 *
 * <p>An instance is used by one thread at a time; {@link #read} may be called for any number of
 * files.
 */
public final class HardenedXml {

  /** Receives the events of one file; an exception it throws stops reading. */
  public interface Events {

    /**
     * An element starts. The reader is positioned on the start element event.
     *
     * @param reader the reader
     * @param line the 1-based line of the start tag's {@code <}, or 0 if unknown
     * @param column the 1-based column of the start tag's {@code <}, or 0 if unknown
     * @throws XMLStreamException to stop reading
     */
    void startElement(XMLStreamReader reader, int line, int column) throws XMLStreamException;

    /**
     * An element ends. The reader is positioned on the end element event.
     *
     * @param reader the reader
     * @throws XMLStreamException to stop reading
     */
    void endElement(XMLStreamReader reader) throws XMLStreamException;

    /**
     * Character data (text, CDATA or whitespace). The reader is positioned on the event.
     *
     * @param reader the reader
     * @throws XMLStreamException to stop reading
     */
    void text(XMLStreamReader reader) throws XMLStreamException;
  }

  /**
   * How reading a file ended.
   *
   * @param outcome the file's outcome as PROJ-4 defines it
   * @param problem the reading problem that stopped reading ({@link ProblemCode#FILE_UNREADABLE},
   *     {@link ProblemCode#XML_NOT_WELL_FORMED}, {@link ProblemCode#ENCODING_ERROR}, {@link
   *     ProblemCode#DTD_NOT_ALLOWED} or {@link ProblemCode#LIMIT_EXCEEDED}), or {@code null} if the
   *     file was read to its end
   */
  public record Result(FileOutcome outcome, @Nullable ReadingProblem problem) {

    /** Checks the components. */
    public Result {
      Objects.requireNonNull(outcome, "outcome");
    }
  }

  private final GmlReader.Opener opener;
  private final XMLInputFactory factory = GmlReader.factory();

  HardenedXml(GmlReader.Opener opener) {
    this.opener = opener;
  }

  /**
   * A reader of snapshot files.
   *
   * @return the reader
   */
  public static HardenedXml create() {
    return new HardenedXml(SnapshotFiles::open);
  }

  /**
   * Reads one listed file of a snapshot and hands its events to {@code events}. A file that must
   * not or cannot be opened gives {@link ProblemCode#FILE_UNREADABLE} without any event.
   *
   * @param files the snapshot's files
   * @param path a listed, snapshot-relative path
   * @param events the receiver
   * @return the outcome and the problem that stopped reading, if any
   * @throws InterruptedException if the thread was interrupted (never a reading problem); the
   *     interrupt status is cleared
   */
  public Result read(SnapshotFiles files, String path, Events events) throws InterruptedException {
    if (Thread.interrupted()) {
      throw new InterruptedException("reading was interrupted");
    }
    Path resolved = files.resolve(path);
    InputStream in = null;
    if (resolved != null) {
      try {
        in = opener.open(files, resolved);
      } catch (ClosedByInterruptException | InterruptedIOException e) {
        throw interrupted();
      } catch (IOException e) {
        in = null;
      }
    }
    if (in == null) {
      return new Result(
          FileOutcome.NOT_READ, ReadingProblem.of(ProblemCode.FILE_UNREADABLE, path, 0, 0));
    }
    return new Pass(path, events).run(in);
  }

  /** One file. */
  private final class Pass {
    private final String path;
    private final Events events;
    private boolean rootStarted;
    private boolean gmlSeen;

    Pass(String path, Events events) {
      this.path = path;
      this.events = events;
    }

    Result run(InputStream raw) throws InterruptedException {
      InputStream in = new BufferedInputStream(raw, 1 << 16);
      try {
        return read(in);
      } finally {
        try {
          in.close();
        } catch (IOException e) {
          // the file has been read; a failure to close it changes nothing
        }
      }
    }

    private Result read(InputStream in) throws InterruptedException {
      byte[] head = new byte[EncodingDetector.HEAD];
      int length;
      try {
        in.mark(EncodingDetector.HEAD);
        length = in.readNBytes(head, 0, head.length);
        in.reset();
      } catch (IOException e) {
        if (isInterruption(e)) {
          throw interrupted();
        }
        return stop(ProblemCode.FILE_UNREADABLE, null, 0, 0);
      }
      EncodingDetector.Detected detected = EncodingDetector.detect(head, length);
      if (detected == null) {
        return stop(ProblemCode.ENCODING_ERROR, null, 1, 1);
      }
      GuardedReader guard;
      try {
        in.skipNBytes(detected.bomLength());
        guard = new GuardedReader(in, detected.charset());
      } catch (IOException e) {
        return stop(ProblemCode.FILE_UNREADABLE, null, 0, 0);
      }
      XMLStreamReader x = null;
      try {
        x = create(guard);
        walk(x, guard);
      } catch (XMLStreamException e) {
        Throwable cause = cause(e);
        if (cause instanceof ReadInterrupted) {
          throw interrupted();
        }
        if (cause instanceof StopReading s) {
          return stop(s.code, s.limit, s.line, s.column);
        }
        Location location = e.getLocation();
        int line = location == null ? 0 : Math.max(0, location.getLineNumber());
        int column = location == null || line == 0 ? 0 : Math.max(0, location.getColumnNumber());
        return stop(ProblemCode.XML_NOT_WELL_FORMED, null, line, column);
      } finally {
        if (x != null) {
          try {
            x.close();
          } catch (XMLStreamException e) {
            // nothing to report
          }
        }
      }
      return new Result(gmlSeen ? FileOutcome.READ : FileOutcome.NOT_GML_32, null);
    }

    private Result stop(ProblemCode code, @Nullable Limit limit, int line, int column) {
      return new Result(
          rootStarted ? FileOutcome.INCOMPLETE : FileOutcome.NOT_READ,
          new ReadingProblem(code, path, line, column, limit, null, 0, 0));
    }

    private void walk(XMLStreamReader x, GuardedReader guard)
        throws XMLStreamException, InterruptedException {
      while (true) {
        int event = next(x);
        if (event < 0) {
          return;
        }
        if (Thread.currentThread().isInterrupted()) {
          throw interrupted();
        }
        switch (event) {
          case XMLStreamConstants.START_ELEMENT -> {
            guard.takeStartTag();
            rootStarted = true;
            if (!gmlSeen) {
              gmlSeen = usesGml(x);
            }
            events.startElement(x, guard.tagLine, guard.tagColumn);
          }
          case XMLStreamConstants.END_ELEMENT -> events.endElement(x);
          case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE ->
              events.text(x);
          default -> {
            // comments, processing instructions, document start and end
          }
        }
      }
    }
  }

  /**
   * Whether a {@code gml:id} is valid: an XML NCName, the rule of {@link
   * ProblemCode#INVALID_GML_ID}.
   *
   * @param id the value
   * @return {@code true} if it is a valid NCName
   */
  public static boolean isValidGmlId(String id) {
    return Xml.isNcName(id);
  }

  /**
   * The GML 3.2 namespace URI.
   *
   * @return {@code http://www.opengis.net/gml/3.2}
   */
  public static String gmlNamespace() {
    return Xml.GML_32;
  }

  private static boolean usesGml(XMLStreamReader x) {
    if (Xml.GML_32.equals(x.getNamespaceURI())) {
      return true;
    }
    for (int i = 0; i < x.getAttributeCount(); i++) {
      if (Xml.GML_32.equals(x.getAttributeNamespace(i))) {
        return true;
      }
    }
    return false;
  }

  private XMLStreamReader create(GuardedReader guard) throws XMLStreamException {
    try {
      return factory.createXMLStreamReader(guard);
    } catch (RuntimeException e) {
      throw parserFailure(e);
    }
  }

  /** The next event, or -1 at the end. */
  private static int next(XMLStreamReader x) throws XMLStreamException {
    try {
      return x.hasNext() ? x.next() : -1;
    } catch (RuntimeException e) {
      throw parserFailure(e);
    }
  }

  /** A failure of the parser itself on malformed input; its message is never used. */
  private static XMLStreamException parserFailure(RuntimeException e) {
    return new XMLStreamException("parser failure", (Location) null, e);
  }

  private static @Nullable Throwable cause(XMLStreamException e) {
    Throwable t = e;
    for (int i = 0; i < 16 && t != null; i++) {
      if (t instanceof StopReading || t instanceof ReadInterrupted) {
        return t;
      }
      if (t instanceof ClosedByInterruptException || t instanceof InterruptedIOException) {
        return new ReadInterrupted();
      }
      t =
          t instanceof XMLStreamException xse && xse.getNestedException() != null
              ? xse.getNestedException()
              : t.getCause();
    }
    return null;
  }

  private static boolean isInterruption(IOException e) {
    return e instanceof ClosedByInterruptException
        || e instanceof InterruptedIOException
        || Thread.currentThread().isInterrupted();
  }

  private static InterruptedException interrupted() {
    Thread.interrupted();
    return new InterruptedException("reading was interrupted");
  }
}
