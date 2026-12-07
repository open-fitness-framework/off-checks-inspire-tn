package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.stream.Location;
import javax.xml.stream.XMLStreamReader;
import javax.xml.validation.Schema;
import javax.xml.validation.ValidatorHandler;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.HardenedXml;
import org.xml.sax.ErrorHandler;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.AttributesImpl;

/**
 * Validates one file: the events of the hardened parser ({@link HardenedXml}) go into the JDK's
 * validator, which never reads the file itself and never loads a schema ({@code xsi:schemaLocation}
 * is not followed: the compiled schema set is all there is). Every error is masked and added to the
 * findings with the position where the validator noticed it and the path of the open element;
 * warnings are only counted. Validation goes on to the end of the file.
 */
final class FileValidation implements HardenedXml.Events {

  /** The most distinct child names per element whose sibling positions are kept. */
  static final int MAX_CHILD_NAMES = 10_000;

  private static final String GML = HardenedXml.gmlNamespace();

  /** An open element. */
  private static final class Frame {
    final String prefix;
    final String namespace;
    final String localName;
    final int index;
    final ElementPath.@Nullable Counter siblings;
    @Nullable String idPrefix;
    @Nullable String id;
    final List<String> prefixes = new ArrayList<>();
    final List<String> values = new ArrayList<>();
    final StringBuilder text = new StringBuilder();
    @Nullable Map<String, ElementPath.Counter> children;

    Frame(
        String prefix,
        String namespace,
        String localName,
        int index,
        ElementPath.@Nullable Counter siblings) {
      this.prefix = prefix;
      this.namespace = namespace;
      this.localName = localName;
      this.index = index;
      this.siblings = siblings;
    }

    ElementPath.Step step(boolean anchor) {
      return new ElementPath.Step(
          prefix,
          namespace,
          localName,
          index,
          siblings,
          anchor ? idPrefix : null,
          anchor ? id : null);
    }
  }

  private final ValidatorHandler validator;
  private final Findings findings;
  private final int fileIndex;
  private final String file;
  private final List<Frame> open = new ArrayList<>();
  private @Nullable Frame root;
  private int line;
  private int column;
  private long errors;
  private long warnings;

  FileValidation(Schema schema, Findings findings, int fileIndex, String file) {
    this.findings = findings;
    this.fileIndex = fileIndex;
    this.file = file;
    this.validator = schema.newValidatorHandler();
    try {
      validator.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      validator.setProperty(SchemaSet.LOCALE, Locale.ROOT);
    } catch (SAXNotRecognizedException | SAXNotSupportedException e) {
      throw new IllegalStateException("the JDK's validator refuses hardening", e);
    }
    validator.setResourceResolver((type, namespace, publicId, systemId, baseUri) -> {
      throw new IllegalStateException("the validator must not load anything");
    });
    validator.setErrorHandler(new Collector());
    validator.setDocumentLocator(new Position());
    try {
      validator.startDocument();
    } catch (SAXException e) {
      throw new IllegalStateException("the validator does not start", e);
    }
  }

  /**
   * The number of validation errors.
   *
   * @return the count
   */
  long errors() {
    return errors;
  }

  /**
   * The handler the validator reports to; visible for tests of the warning count.
   *
   * @return the error handler
   */
  ErrorHandler errorHandler() {
    return validator.getErrorHandler();
  }

  /**
   * The number of validator warnings.
   *
   * @return the count
   */
  long warnings() {
    return warnings;
  }

  /**
   * Ends the document after the file was read to its end (identity references are checked here).
   */
  void endDocument() {
    call(validator::endDocument);
  }

  /**
   * The path of the open element, for a reading problem.
   *
   * @return the path, or {@code null} if no element is open
   */
  @Nullable ElementPath openPath() {
    return open.isEmpty() ? null : path(open);
  }

  @Override
  public void startElement(XMLStreamReader x, int tagLine, int tagColumn) {
    line = tagLine;
    column = tagColumn;
    String namespace = nonNull(x.getNamespaceURI());
    String prefix = nonNull(x.getPrefix());
    String local = x.getLocalName();
    Frame parent = open.isEmpty() ? null : open.get(open.size() - 1);
    Frame frame;
    if (parent == null) {
      frame = new Frame(prefix, namespace, local, 1, null);
      root = frame;
    } else {
      parent.text.setLength(0);
      Map<String, ElementPath.Counter> children = parent.children;
      if (children == null) {
        children = new HashMap<>();
        parent.children = children;
      }
      String key = namespace + '\u0000' + local;
      ElementPath.Counter counter = children.get(key);
      if (counter == null && children.size() < MAX_CHILD_NAMES) {
        counter = new ElementPath.Counter();
        children.put(key, counter);
      }
      if (counter != null) {
        counter.count++;
      }
      frame = new Frame(prefix, namespace, local, counter == null ? 0 : counter.count, counter);
    }
    AttributesImpl attributes = new AttributesImpl();
    for (int i = 0; i < x.getAttributeCount(); i++) {
      String attributeNamespace = nonNull(x.getAttributeNamespace(i));
      String attributeLocal = x.getAttributeLocalName(i);
      String attributePrefix = nonNull(x.getAttributePrefix(i));
      String value = x.getAttributeValue(i);
      frame.values.add(value);
      if (GML.equals(attributeNamespace)
          && attributeLocal.equals("id")
          && HardenedXml.isValidGmlId(value)) {
        frame.idPrefix = attributePrefix;
        frame.id = value;
      }
      attributes.addAttribute(
          attributeNamespace,
          attributeLocal,
          attributePrefix.isEmpty() ? attributeLocal : attributePrefix + ":" + attributeLocal,
          nonNullType(x.getAttributeType(i)),
          value);
    }
    open.add(frame);
    for (int i = 0; i < x.getNamespaceCount(); i++) {
      String declared = nonNull(x.getNamespacePrefix(i));
      frame.prefixes.add(declared);
      String uri = nonNull(x.getNamespaceURI(i));
      call(() -> validator.startPrefixMapping(declared, uri));
    }
    String qName = prefix.isEmpty() ? local : prefix + ":" + local;
    call(() -> validator.startElement(namespace, local, qName, attributes));
  }

  @Override
  public void endElement(XMLStreamReader x) {
    at(x.getLocation());
    Frame frame = open.get(open.size() - 1);
    String qName = frame.prefix.isEmpty() ? frame.localName : frame.prefix + ":" + frame.localName;
    call(() -> validator.endElement(frame.namespace, frame.localName, qName));
    for (String prefix : frame.prefixes) {
      call(() -> validator.endPrefixMapping(prefix));
    }
    open.remove(open.size() - 1);
  }

  @Override
  public void text(XMLStreamReader x) {
    if (open.isEmpty()) {
      return;
    }
    at(x.getLocation());
    char[] chars = x.getTextCharacters();
    int start = x.getTextStart();
    int length = x.getTextLength();
    open.get(open.size() - 1).text.append(chars, start, length);
    call(() -> validator.characters(chars, start, length));
  }

  private void at(@Nullable Location location) {
    line = location == null ? 0 : Math.max(0, location.getLineNumber());
    column = location == null || line == 0 ? 0 : Math.max(0, location.getColumnNumber());
  }

  private interface SaxCall {
    void run() throws SAXException;
  }

  /** The collector never throws, so the validator only throws when it cannot go on at all. */
  private static void call(SaxCall call) {
    try {
      call.run();
    } catch (SAXException e) {
      throw new IllegalStateException("the validator stopped", e);
    }
  }

  private List<String> values() {
    if (open.isEmpty()) {
      return List.of();
    }
    Frame top = open.get(open.size() - 1);
    List<String> values = new ArrayList<>(top.values);
    values.add(top.text.toString());
    return values;
  }

  private @Nullable ElementPath currentPath() {
    if (!open.isEmpty()) {
      return path(open);
    }
    Frame r = root;
    return r == null ? null : path(List.of(r));
  }

  private static ElementPath path(List<Frame> frames) {
    int anchor = -1;
    for (int i = frames.size() - 1; i >= 0; i--) {
      if (frames.get(i).id != null) {
        anchor = i;
        break;
      }
    }
    List<ElementPath.Step> steps = new ArrayList<>();
    for (int i = Math.max(0, anchor); i < frames.size(); i++) {
      steps.add(frames.get(i).step(i == anchor));
    }
    return new ElementPath(anchor < 0, steps);
  }

  private void report(SAXParseException e) {
    errors++;
    String message = e.getMessage();
    Masking.Masked masked = Masking.mask(message == null ? "" : message, values());
    findings.add(
        masked.constraint(), masked.message(), fileIndex, file, line, column, this::currentPath);
  }

  /** Errors go to the findings, warnings are counted. */
  private final class Collector implements ErrorHandler {
    @Override
    public void warning(SAXParseException e) {
      warnings++;
    }

    @Override
    public void error(SAXParseException e) {
      report(e);
    }

    @Override
    public void fatalError(SAXParseException e) {
      report(e);
    }
  }

  /** The position the validator sees; its exceptions are never shown. */
  private final class Position implements Locator {
    @Override
    public @Nullable String getPublicId() {
      return null;
    }

    @Override
    public String getSystemId() {
      return file;
    }

    @Override
    public int getLineNumber() {
      return line;
    }

    @Override
    public int getColumnNumber() {
      return column;
    }
  }

  private static String nonNull(@Nullable String s) {
    return s == null ? "" : s;
  }

  private static String nonNullType(@Nullable String s) {
    return s == null ? "CDATA" : s;
  }
}
