package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.Location;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/** Reads one file of a snapshot into a {@link GmlSnapshot}: one instance per reading pass. */
final class FileParser {

  private static final int FRAMES = Limit.ELEMENT_DEPTH.value() + 2;

  /** The state of one open element; frame 0 stands for the document. */
  private static final class Frame {
    int object;
    int enclosing;
    int line;
    int column;
    int name;
    boolean hasChild;
    boolean hasText;
    boolean identifier;
    boolean capture;
    @Nullable String nilReason;
    @Nullable String codeSpace;
    final StringBuilder text = new StringBuilder();
    final List<RuleMatch> matches = new ArrayList<>();
    final List<Slot> slots = new ArrayList<>();
    final List<String> ruleValues = new ArrayList<>();

    void reset() {
      object = -1;
      enclosing = -1;
      hasChild = false;
      hasText = false;
      identifier = false;
      capture = false;
      nilReason = null;
      codeSpace = null;
      text.setLength(0);
      matches.clear();
      slots.clear();
      ruleValues.clear();
    }
  }

  /** A composite rule applied to one property element of one object. */
  private static final class RuleMatch {
    final int rule;
    final IdentifierRule definition;
    final int object;
    final int objectDepth;
    final @Nullable String[] values;
    final boolean[] claimed;

    RuleMatch(int rule, IdentifierRule definition, int object, int objectDepth) {
      this.rule = rule;
      this.definition = definition;
      this.object = object;
      this.objectDepth = objectDepth;
      this.values = new String[definition.children().size()];
      this.claimed = new boolean[definition.children().size()];
    }

    int propertyDepth() {
      return objectDepth + 1;
    }
  }

  /** A child element whose text gives a rule match one value. */
  private record Slot(RuleMatch match, int child) {}

  /** A reference or void property found before the file showed any GML 3.2. */
  private record Pending(
      boolean reference,
      int line,
      int column,
      int name,
      int enclosing,
      @Nullable String value,
      boolean xsiNil) {}

  private final GmlSnapshot index;
  private final List<IdentifierRule> rules;
  private final XMLInputFactory factory;
  private final Frame[] frames = new Frame[FRAMES];
  private final List<RuleMatch> active = new ArrayList<>();
  private final List<Pending> pending = new ArrayList<>();

  private int file;
  private String path = "";
  private boolean rootStarted;
  private boolean gmlSeen;
  private int depth;

  FileParser(GmlSnapshot index, List<IdentifierRule> rules, XMLInputFactory factory) {
    this.index = index;
    this.rules = rules;
    this.factory = factory;
    for (int i = 0; i < FRAMES; i++) {
      frames[i] = new Frame();
    }
  }

  /**
   * Reads one file and closes the stream.
   *
   * @param fileIndex the file's number in the snapshot
   * @param filePath its snapshot-relative path
   * @param raw its bytes
   * @return its outcome
   * @throws InterruptedException if the thread was interrupted
   */
  FileOutcome parse(int fileIndex, String filePath, InputStream raw) throws InterruptedException {
    file = fileIndex;
    path = filePath;
    rootStarted = false;
    gmlSeen = false;
    depth = 0;
    frames[0].reset();
    active.clear();
    pending.clear();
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

  private FileOutcome read(InputStream in) throws InterruptedException {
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
    if (!gmlSeen) {
      pending.clear();
      index.addProblem(ReadingProblem.of(ProblemCode.NOT_GML_32, path, 0, 0));
      return FileOutcome.NOT_GML_32;
    }
    return FileOutcome.READ;
  }

  private FileOutcome stop(ProblemCode code, @Nullable Limit limit, int line, int column) {
    index.addProblem(new ReadingProblem(code, path, line, column, limit, null, 0, 0));
    if (rootStarted) {
      flushPending();
      return FileOutcome.INCOMPLETE;
    }
    pending.clear();
    return FileOutcome.NOT_READ;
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
        case XMLStreamConstants.START_ELEMENT -> startElement(x, guard);
        case XMLStreamConstants.END_ELEMENT -> endElement();
        case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE ->
            text(x);
        default -> {
          // comments, processing instructions, document start and end
        }
      }
    }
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

  private void startElement(XMLStreamReader x, GuardedReader guard) throws XMLStreamException {
    guard.takeStartTag();
    int line = guard.tagLine;
    int column = guard.tagColumn;
    if (depth + 1 >= FRAMES) {
      // the guarded stream stops deeper nesting first; this only protects the frames
      throw new XMLStreamException(
          "depth",
          (Location) null,
          new StopReading(ProblemCode.LIMIT_EXCEEDED, Limit.ELEMENT_DEPTH, line, column));
    }
    Frame parent = frames[depth];
    depth++;
    Frame frame = frames[depth];
    frame.reset();
    parent.hasChild = true;
    rootStarted = true;

    String ns = nonNull(x.getNamespaceURI());
    QName name = new QName(ns, x.getLocalName());
    boolean gml = Xml.GML_32.equals(ns);
    String gmlId = null;
    String href = null;
    String nilReason = null;
    String codeSpace = null;
    boolean xsiNil = false;
    for (int i = 0; i < x.getAttributeCount(); i++) {
      String attributeNs = nonNull(x.getAttributeNamespace(i));
      String local = x.getAttributeLocalName(i);
      switch (attributeNs) {
        case Xml.GML_32 -> {
          gml = true;
          if (local.equals("id")) {
            gmlId = x.getAttributeValue(i);
          }
        }
        case Xml.XLINK -> {
          if (local.equals("href")) {
            href = x.getAttributeValue(i);
          }
        }
        case Xml.XSI -> {
          if (local.equals("nil")) {
            String v = Xml.trim(x.getAttributeValue(i));
            xsiNil = v.equals("true") || v.equals("1");
          }
        }
        case XMLConstants.NULL_NS_URI -> {
          if (local.equals("nilReason")) {
            nilReason = x.getAttributeValue(i);
          } else if (local.equals("codeSpace")) {
            codeSpace = x.getAttributeValue(i);
          }
        }
        default -> {
          // other attributes change nothing
        }
      }
    }
    if (gml && !gmlSeen) {
      gmlSeen = true;
      flushPending();
    }

    int nameIndex = index.name(name);
    frame.line = line;
    frame.column = column;
    frame.name = nameIndex;
    frame.enclosing = parent.enclosing;
    if (gmlId != null) {
      int object = index.objectCount();
      if (!Xml.isNcName(gmlId)) {
        index.addProblem(
            new ReadingProblem(ProblemCode.INVALID_GML_ID, path, line, column, null, gmlId, 0, 0));
      }
      int first =
          index.addObject(
              file, line, column, nameIndex, gmlId, depth == 1 || depth == 3, parent.enclosing);
      if (first >= 0) {
        index.addProblem(
            new ReadingProblem(
                ProblemCode.DUPLICATE_GML_ID,
                path,
                line,
                column,
                null,
                gmlId,
                index.objectLine(first),
                index.objectColumn(first)));
      }
      frame.object = object;
      frame.enclosing = object;
    }
    if (href != null) {
      addReference(line, column, nameIndex, frame.enclosing, href);
    }
    if (xsiNil) {
      addVoid(line, column, nameIndex, frame.enclosing, nilReason, true);
    } else {
      frame.nilReason = nilReason;
    }

    if (parent.object >= 0) {
      if (Xml.GML_32.equals(ns) && name.getLocalPart().equals("identifier")) {
        frame.identifier = true;
        frame.codeSpace = codeSpace;
        frame.capture = true;
      }
      for (int r = 0; r < rules.size(); r++) {
        if (rules.get(r).property().equals(name)) {
          RuleMatch match = new RuleMatch(r, rules.get(r), parent.object, depth - 1);
          frame.matches.add(match);
          active.add(match);
        }
      }
    }
    for (RuleMatch match : active) {
      if (match.propertyDepth() < depth) {
        List<QName> children = match.definition.children();
        for (int c = 0; c < children.size(); c++) {
          if (!match.claimed[c] && children.get(c).equals(name)) {
            match.claimed[c] = true;
            frame.slots.add(new Slot(match, c));
            frame.capture = true;
          }
        }
      }
    }
  }

  private void text(XMLStreamReader x) {
    if (depth == 0) {
      return;
    }
    Frame frame = frames[depth];
    if (frame.capture) {
      frame.text.append(x.getTextCharacters(), x.getTextStart(), x.getTextLength());
    }
    if (frame.nilReason != null
        && !frame.hasText
        && !Xml.isAllWhitespace(x.getTextCharacters(), x.getTextStart(), x.getTextLength())) {
      frame.hasText = true;
    }
  }

  private void endElement() {
    Frame frame = frames[depth];
    if (frame.capture) {
      String value = Xml.trim(frame.text.toString());
      if (frame.identifier) {
        index.addIdentifier(frames[depth - 1].object, frame.codeSpace, value, -1);
      }
      for (Slot slot : frame.slots) {
        slot.match().values[slot.child()] = value;
      }
    }
    for (RuleMatch match : frame.matches) {
      active.remove(match);
      boolean complete = true;
      for (int c = 0; c < match.values.length; c++) {
        if (match.definition.needs(c) && match.values[c] == null) {
          complete = false;
        }
      }
      index.countRule(match.rule, complete);
      if (complete) {
        String value = match.definition.join(match.values);
        List<String> seen = frames[match.objectDepth].ruleValues;
        if (!seen.contains(value)) {
          seen.add(value);
          index.addIdentifier(match.object, null, value, match.rule);
        }
      }
    }
    String nilReason = frame.nilReason;
    if (nilReason != null && !frame.hasChild && !frame.hasText) {
      addVoid(frame.line, frame.column, frame.name, frame.enclosing, nilReason, false);
    }
    depth--;
  }

  private void addReference(int line, int column, int name, int enclosing, String value) {
    if (gmlSeen) {
      index.addReference(line, column, name, enclosing, value);
    } else {
      pending.add(new Pending(true, line, column, name, enclosing, value, false));
    }
  }

  private void addVoid(
      int line, int column, int name, int enclosing, @Nullable String nilReason, boolean xsiNil) {
    if (gmlSeen) {
      index.addVoid(line, column, name, enclosing, nilReason, xsiNil);
    } else {
      pending.add(new Pending(false, line, column, name, enclosing, nilReason, xsiNil));
    }
  }

  private void flushPending() {
    for (Pending p : pending) {
      String value = p.value();
      if (p.reference() && value != null) {
        index.addReference(p.line(), p.column(), p.name(), p.enclosing(), value);
      } else {
        index.addVoid(p.line(), p.column(), p.name(), p.enclosing(), value, p.xsiNil());
      }
    }
    pending.clear();
  }

  private static String nonNull(@Nullable String s) {
    return s == null ? "" : s;
  }
}
