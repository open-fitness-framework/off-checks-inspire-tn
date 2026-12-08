package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/**
 * Streams the files of a snapshot through {@link HardenedXml} (PROJ-4's hardening, limits, outcomes
 * and positions) and hands every element with one of the requested names to a {@link Sink} when it
 * ends: with its {@code xlink:href}, whether it is void, the name of its parent if that is an
 * object, and its {@code gml:id}-anchored path. Nothing is indexed.
 *
 * <p>As in PROJ-4's object reader, elements found before a file shows any GML 3.2 are held back:
 * dropped if the file is {@link FileOutcome#NOT_GML_32} or {@link FileOutcome#NOT_READ}, handed on
 * if it is read or stops {@link FileOutcome#INCOMPLETE}.
 *
 * <p>An instance is used by one thread at a time.
 */
public final class PropertyReader {

  /** Builds the path of an element only when it is needed. */
  public interface PathSource {
    /**
     * The path.
     *
     * @return the path of the element
     */
    ElementPath path();
  }

  /** Receives the requested elements in document order of their end tags. */
  public interface Sink {
    /**
     * One requested element ended.
     *
     * @param element the element
     * @param path builds its path; valid during this call and, for held-back elements, later
     */
    void property(PropertyElement element, PathSource path);
  }

  private final HardenedXml xml;
  private final Set<QName> names;

  PropertyReader(HardenedXml xml, Set<QName> names) {
    this.xml = Objects.requireNonNull(xml, "xml");
    this.names = Set.copyOf(names);
  }

  /**
   * A reader for elements with the given names.
   *
   * @param names the namespaces and local names
   * @return the reader
   */
  public static PropertyReader create(Set<QName> names) {
    return new PropertyReader(HardenedXml.create(), names);
  }

  /**
   * Reads one listed file.
   *
   * @param files the snapshot's files
   * @param path a listed, snapshot-relative path
   * @param sink the receiver of the requested elements
   * @return the file's outcome and the problem that stopped reading, if any
   * @throws InterruptedException if the thread was interrupted; the interrupt status is cleared
   */
  public HardenedXml.Result read(SnapshotFiles files, String path, Sink sink)
      throws InterruptedException {
    Pass pass = new Pass(path, sink);
    HardenedXml.Result result = xml.read(files, path, pass);
    if (result.outcome() == FileOutcome.INCOMPLETE) {
      pass.flush();
    }
    return result;
  }

  /** An open element. */
  private static final class Frame {
    @Nullable QName name;
    boolean object;
    boolean requested;
    int line;
    int column;
    @Nullable String href;
    @Nullable String nilReason;
    boolean xsiNil;
    boolean hasChild;
    boolean hasText;
  }

  /** An element held back until the file shows GML 3.2. */
  private record Held(PropertyElement element, ElementPath path) {}

  /** One file. */
  private final class Pass implements HardenedXml.Events {
    private final String file;
    private final Sink sink;
    private final ElementPaths paths = new ElementPaths();
    private final List<Frame> frames = new ArrayList<>();
    private final List<Held> held = new ArrayList<>();
    private int depth;
    private boolean gmlSeen;

    Pass(String file, Sink sink) {
      this.file = file;
      this.sink = sink;
    }

    @Override
    public void startElement(XMLStreamReader x, int line, int column) {
      paths.start(x);
      if (depth > 0) {
        frames.get(depth - 1).hasChild = true;
      }
      if (frames.size() == depth) {
        frames.add(new Frame());
      }
      Frame frame = frames.get(depth++);
      String namespace = x.getNamespaceURI();
      QName name = new QName(namespace == null ? "" : namespace, x.getLocalName());
      boolean gml = Xml.GML_32.equals(namespace);
      boolean object = false;
      String href = null;
      String nilReason = null;
      boolean xsiNil = false;
      for (int i = 0; i < x.getAttributeCount(); i++) {
        String attributeNamespace = x.getAttributeNamespace(i);
        String local = x.getAttributeLocalName(i);
        if (Xml.GML_32.equals(attributeNamespace)) {
          gml = true;
          if (local.equals("id")) {
            object = true;
          }
        } else if (Xml.XLINK.equals(attributeNamespace)) {
          if (local.equals("href")) {
            href = x.getAttributeValue(i);
          }
        } else if (Xml.XSI.equals(attributeNamespace)) {
          if (local.equals("nil")) {
            String v = Xml.trim(x.getAttributeValue(i));
            xsiNil = v.equals("true") || v.equals("1");
          }
        } else if ((attributeNamespace == null
                || XMLConstants.NULL_NS_URI.equals(attributeNamespace))
            && local.equals("nilReason")) {
          nilReason = x.getAttributeValue(i);
        }
      }
      if (gml && !gmlSeen) {
        gmlSeen = true;
        flush();
      }
      frame.name = name;
      frame.object = object;
      frame.requested = names.contains(name);
      frame.line = line;
      frame.column = column;
      frame.href = href;
      frame.nilReason = nilReason;
      frame.xsiNil = xsiNil;
      frame.hasChild = false;
      frame.hasText = false;
    }

    @Override
    public void text(XMLStreamReader x) {
      if (depth == 0) {
        return;
      }
      Frame frame = frames.get(depth - 1);
      if (frame.requested
          && !frame.hasText
          && !Xml.isAllWhitespace(x.getTextCharacters(), x.getTextStart(), x.getTextLength())) {
        frame.hasText = true;
      }
    }

    @Override
    public void endElement(XMLStreamReader x) {
      Frame frame = frames.get(depth - 1);
      if (frame.requested) {
        Frame parent = depth > 1 ? frames.get(depth - 2) : null;
        QName parentObject = parent != null && parent.object ? parent.name : null;
        boolean isVoid =
            frame.xsiNil || (frame.nilReason != null && !frame.hasChild && !frame.hasText);
        PropertyElement element =
            new PropertyElement(
                file,
                frame.line,
                frame.column,
                Objects.requireNonNull(frame.name),
                parentObject,
                frame.href,
                isVoid,
                frame.nilReason);
        if (gmlSeen) {
          sink.property(element, () -> Objects.requireNonNull(paths.openPath()));
        } else {
          held.add(new Held(element, Objects.requireNonNull(paths.openPath())));
        }
      }
      depth--;
      paths.end();
    }

    void flush() {
      for (Held h : held) {
        sink.property(h.element(), h::path);
      }
      held.clear();
    }
  }
}
