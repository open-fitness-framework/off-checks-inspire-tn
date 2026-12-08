package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.Location;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/**
 * Reads one file of a snapshot and hands what it finds to a {@link Collector}: the lean index in
 * the first reading pass, the records of the element at hand in the second. One instance per pass.
 */
final class FileParser implements HardenedXml.Events {

  private static final int FRAMES = Limit.ELEMENT_DEPTH.value() + 2;

  private static final QName DOCUMENT = new QName("");

  /** The state of one open element; frame 0 stands for the document. */
  private static final class Frame {
    int object;
    int enclosing;
    @Nullable String enclosingId;
    @Nullable QName enclosingName;
    boolean identified;
    int line;
    int column;
    QName name = DOCUMENT;
    @Nullable QName outer;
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
      enclosingId = null;
      enclosingName = null;
      identified = false;
      outer = null;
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
    final int objectDepth;
    final @Nullable String[] values;
    final boolean[] claimed;

    RuleMatch(int rule, IdentifierRule definition, int objectDepth) {
      this.rule = rule;
      this.definition = definition;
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
      QName name,
      int enclosing,
      @Nullable String enclosingId,
      @Nullable QName outer,
      @Nullable String value,
      boolean xsiNil,
      boolean mayBeVoid) {}

  private final Collector index;
  private final List<IdentifierRule> rules;
  private final HardenedXml xml;
  private final Frame[] frames = new Frame[FRAMES];
  private final List<RuleMatch> active = new ArrayList<>();
  private final List<Pending> pending = new ArrayList<>();

  private String path = "";
  private boolean gmlSeen;
  private int depth;
  private int nextObject;

  FileParser(Collector index, List<IdentifierRule> rules, HardenedXml xml) {
    this.index = index;
    this.rules = rules;
    this.xml = xml;
    for (int i = 0; i < FRAMES; i++) {
      frames[i] = new Frame();
    }
  }

  /**
   * Reads one file.
   *
   * @param firstObject the number of the file's first object in the snapshot
   * @param filePath its snapshot-relative path
   * @param files the snapshot's files
   * @param companion further events of the same file, or {@code null}
   * @return its outcome
   * @throws InterruptedException if the thread was interrupted
   */
  FileOutcome parse(
      int firstObject, String filePath, SnapshotFiles files, HardenedXml.@Nullable Events companion)
      throws InterruptedException {
    nextObject = firstObject;
    path = filePath;
    gmlSeen = false;
    depth = 0;
    frames[0].reset();
    active.clear();
    pending.clear();
    HardenedXml.Result result =
        xml.read(files, filePath, companion == null ? this : new Tee(this, companion));
    ReadingProblem problem = result.problem();
    if (problem != null) {
      index.problem(problem);
      if (result.outcome() == FileOutcome.INCOMPLETE) {
        flushPending();
      } else {
        pending.clear();
      }
      return result.outcome();
    }
    if (result.outcome() == FileOutcome.NOT_GML_32) {
      pending.clear();
      index.problem(ReadingProblem.of(ProblemCode.NOT_GML_32, path, 0, 0));
    }
    return result.outcome();
  }

  /** The events of one file to the parser first, then to a companion. */
  private record Tee(HardenedXml.Events first, HardenedXml.Events second)
      implements HardenedXml.Events {

    @Override
    public void startElement(XMLStreamReader reader, int line, int column)
        throws XMLStreamException {
      first.startElement(reader, line, column);
      second.startElement(reader, line, column);
    }

    @Override
    public void endElement(XMLStreamReader reader) throws XMLStreamException {
      first.endElement(reader);
      second.endElement(reader);
    }

    @Override
    public void text(XMLStreamReader reader) throws XMLStreamException {
      first.text(reader);
      second.text(reader);
    }
  }

  @Override
  public void startElement(XMLStreamReader x, int line, int column) throws XMLStreamException {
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

    frame.line = line;
    frame.column = column;
    frame.name = name;
    frame.enclosing = parent.enclosing;
    frame.enclosingId = parent.enclosingId;
    frame.enclosingName = parent.enclosingName;
    frame.outer = parent.enclosingName;
    if (gmlId != null) {
      int object = nextObject++;
      boolean valid = Xml.isNcName(gmlId);
      if (!valid) {
        index.problem(
            new ReadingProblem(ProblemCode.INVALID_GML_ID, path, line, column, null, gmlId, 0, 0));
      }
      index.object(
          object,
          line,
          column,
          name,
          gmlId,
          valid,
          depth == 1 || depth == 3,
          parent.enclosing,
          parent.enclosingId);
      frame.object = object;
      frame.enclosing = object;
      frame.enclosingId = gmlId;
      frame.enclosingName = name;
    }
    if (href != null) {
      addReference(frame, href, xsiNil || nilReason != null);
    }
    if (xsiNil) {
      addVoid(frame, nilReason, true);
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
          RuleMatch match = new RuleMatch(r, rules.get(r), depth - 1);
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

  @Override
  public void text(XMLStreamReader x) {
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

  @Override
  public void endElement(XMLStreamReader x) {
    Frame frame = frames[depth];
    String nilReason = frame.nilReason;
    if (nilReason != null && !frame.hasChild && !frame.hasText) {
      addVoid(frame, nilReason, false);
    }
    if (frame.capture) {
      String value = Xml.trim(frame.text.toString());
      if (frame.identifier) {
        identifier(frames[depth - 1], value, -1, frame.codeSpace);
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
      index.rule(match.rule, complete);
      if (complete) {
        String value = match.definition.join(match.values);
        Frame owner = frames[match.objectDepth];
        List<String> seen = owner.ruleValues;
        if (!seen.contains(value)) {
          seen.add(value);
          identifier(owner, value, match.rule, null);
        }
      }
    }
    depth--;
  }

  private void identifier(Frame owner, String value, int rule, @Nullable String codeSpace) {
    boolean first = !owner.identified;
    owner.identified = true;
    index.identifier(owner.object, owner.name, codeSpace, value, rule, first);
  }

  private void addReference(Frame frame, String value, boolean mayBeVoid) {
    Pending p =
        new Pending(
            true,
            frame.line,
            frame.column,
            frame.name,
            frame.enclosing,
            frame.enclosingId,
            frame.outer,
            value,
            false,
            mayBeVoid);
    if (gmlSeen) {
      emit(p);
    } else {
      pending.add(p);
    }
  }

  private void addVoid(Frame frame, @Nullable String nilReason, boolean xsiNil) {
    Pending p =
        new Pending(
            false,
            frame.line,
            frame.column,
            frame.name,
            frame.enclosing,
            frame.enclosingId,
            frame.outer,
            nilReason,
            xsiNil,
            false);
    if (gmlSeen) {
      emit(p);
    } else {
      pending.add(p);
    }
  }

  private void emit(Pending p) {
    String value = p.value();
    if (p.reference() && value != null) {
      index.reference(
          p.line(),
          p.column(),
          p.name(),
          p.enclosing(),
          p.enclosingId(),
          p.outer(),
          value,
          p.mayBeVoid());
    } else {
      index.voidProperty(
          p.line(),
          p.column(),
          p.name(),
          p.enclosing(),
          p.enclosingId(),
          p.outer(),
          value,
          p.xsiNil());
    }
  }

  private void flushPending() {
    for (Pending p : pending) {
      emit(p);
    }
    pending.clear();
  }

  private static String nonNull(@Nullable String s) {
    return s == null ? "" : s;
  }
}
