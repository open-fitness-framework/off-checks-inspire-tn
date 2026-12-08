package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.Source;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.ls.LSInput;
import org.w3c.dom.ls.LSResourceResolver;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.SAXParseException;

/**
 * Compiles the schema set of a bundle with the JDK's XML Schema 1.0 implementation. Every entry
 * schema and every {@code import} and {@code include} is looked up only in the bundle, by its URL
 * (a relative location against the URL of the schema that contains it); nothing else is ever
 * accessed. Every schema gets its canonical {@code https} URL as system id, so a schema reached by
 * {@code http} and by {@code https} is loaded once.
 */
final class SchemaSet {

  /**
   * The JAXP property for the locale of the validator's messages. It is set to {@code Locale.ROOT}:
   * the JDK has no {@code _en} message bundle, so {@code Locale.ENGLISH} would fall back to the
   * JVM's default locale, while the root bundle is the English one.
   */
  static final String LOCALE = "http://apache.org/xml/properties/locale";

  private SchemaSet() {}

  /** The compiled set, or why it cannot be compiled. */
  record Compiled(@Nullable Schema schema, @Nullable BundleProblem problem) {}

  /**
   * Compiles the set that starts from the entry schemas.
   *
   * @param bundle the bundle
   * @param entrySchemas the URLs of the entry schemas
   * @return the schema or the problem
   * @throws InterruptedException if the thread was interrupted
   */
  static Compiled compile(SchemaBundle bundle, List<String> entrySchemas)
      throws InterruptedException {
    List<Source> sources = new ArrayList<>();
    Loaded loaded = new Loaded();
    for (String url : entrySchemas) {
      String key = BundleUrls.key(url);
      byte[] bytes = key == null ? null : bundle.get(key);
      if (key == null || bytes == null) {
        return failed(BundleProblem.missing(url));
      }
      String id = BundleUrls.canonical(key);
      if (loaded.add(id, bytes)) {
        StreamSource source = new StreamSource(new Guarded(bytes), id);
        sources.add(source);
      }
    }
    Resolver resolver = new Resolver(bundle, loaded);
    FirstError errors = new FirstError();
    SchemaFactory factory = factory(resolver, errors);
    Schema schema;
    try {
      schema = factory.newSchema(sources.toArray(new Source[0]));
    } catch (SAXException | RuntimeException e) {
      if (isInterruption(e) || Thread.currentThread().isInterrupted()) {
        Thread.interrupted();
        throw new InterruptedException("compiling the schema set was interrupted");
      }
      if (resolver.missing != null) {
        return failed(BundleProblem.missing(resolver.missing));
      }
      if (loaded.doctype != null) {
        return failed(loaded.doctype);
      }
      SAXParseException first = errors.first;
      if (first == null && e instanceof SAXParseException p) {
        first = p;
      }
      return failed(
          first == null
              ? BundleProblem.compile(null, null, 0, 0)
              : BundleProblem.compile(
                  first.getSystemId(),
                  constraint(first.getMessage()),
                  first.getLineNumber(),
                  first.getColumnNumber()));
    }
    if (Thread.interrupted()) {
      throw new InterruptedException("compiling the schema set was interrupted");
    }
    if (resolver.missing != null) {
      return failed(BundleProblem.missing(resolver.missing));
    }
    if (loaded.doctype != null) {
      return failed(loaded.doctype);
    }
    for (String namespace : resolver.withoutLocation) {
      if (!loaded.namespaces.contains(namespace)) {
        return failed(BundleProblem.undeclared(namespace));
      }
    }
    return new Compiled(schema, null);
  }

  private static Compiled failed(BundleProblem problem) {
    return new Compiled(null, problem);
  }

  private static SchemaFactory factory(LSResourceResolver resolver, ErrorHandler errors) {
    SchemaFactory factory = SchemaFactory.newDefaultInstance();
    try {
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setProperty(LOCALE, Locale.ROOT);
    } catch (SAXNotRecognizedException | SAXNotSupportedException e) {
      throw new IllegalStateException("the JDK's XML Schema factory refuses hardening", e);
    }
    factory.setResourceResolver(resolver);
    factory.setErrorHandler(errors);
    return factory;
  }

  /**
   * The XML Schema constraint identifier at the start of a validator message, e.g. {@code
   * src-resolve}; never the rest of the message.
   *
   * @param message the message
   * @return the identifier, or {@code null}
   */
  static @Nullable String constraint(@Nullable String message) {
    if (message == null) {
      return null;
    }
    int colon = message.indexOf(':');
    if (colon <= 0) {
      return null;
    }
    String id = message.substring(0, colon);
    for (int i = 0; i < id.length(); i++) {
      char c = id.charAt(i);
      if (!(c >= 'a' && c <= 'z')
          && !(c >= 'A' && c <= 'Z')
          && !(c >= '0' && c <= '9')
          && c != '-'
          && c != '.'
          && c != '_') {
        return null;
      }
    }
    return id;
  }

  private static boolean isInterruption(Throwable e) {
    Throwable t = e;
    for (int i = 0; i < 16 && t != null; i++) {
      if (t instanceof InterruptedIOException) {
        return true;
      }
      t = t instanceof SAXException s && s.getException() != null ? s.getException() : t.getCause();
    }
    return false;
  }

  /**
   * The schemas handed to the compiler, the target namespaces they declare, and the first one with
   * a document type declaration. A {@code DOCTYPE} in a schema makes the set invalid on every JDK:
   * the schema factory's {@code disallow-doctype-decl} feature is not honoured for schema documents
   * by every JDK release (Java 25 compiles them), so the check refuses them itself.
   */
  private static final class Loaded {
    final Set<String> ids = new HashSet<>();
    final Set<String> namespaces = new HashSet<>();
    @Nullable BundleProblem doctype;

    /** Adds a schema; {@code false} if it was handed over already. */
    boolean add(String id, byte[] bytes) {
      if (!ids.add(id)) {
        return false;
      }
      Root root = root(bytes);
      if (root.namespace() != null) {
        namespaces.add(root.namespace());
      }
      if (root.doctypeLine() > 0 && doctype == null) {
        doctype = BundleProblem.compile(id, null, root.doctypeLine(), root.doctypeColumn());
      }
      return true;
    }
  }

  /**
   * What is read from the prolog and root element of a schema document.
   *
   * @param namespace the target namespace, or {@code null}
   * @param doctypeLine the line of a document type declaration, or 0 if there is none
   * @param doctypeColumn its column, or 0
   */
  record Root(@Nullable String namespace, int doctypeLine, int doctypeColumn) {}

  /** The target namespace of a schema document, read from its root element only. */
  static @Nullable String targetNamespace(byte[] schema) {
    return root(schema).namespace();
  }

  /** The prolog and root element of a schema document; DTDs are seen, never processed. */
  static Root root(byte[] schema) {
    XMLInputFactory f = XMLInputFactory.newDefaultFactory();
    f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    f.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    f.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    XMLStreamReader x = null;
    try {
      x = f.createXMLStreamReader(new ByteArrayInputStream(schema));
      int line = 0;
      int column = 0;
      while (x.hasNext()) {
        int event = x.next();
        if (event == XMLStreamConstants.DTD) {
          line = Math.max(1, x.getLocation().getLineNumber());
          column = Math.max(1, x.getLocation().getColumnNumber());
        } else if (event == XMLStreamConstants.START_ELEMENT) {
          return new Root(x.getAttributeValue(null, "targetNamespace"), line, column);
        }
      }
      return new Root(null, line, column);
    } catch (XMLStreamException | RuntimeException e) {
      return new Root(null, 0, 0); // the compiler reports what is wrong with the document
    } finally {
      if (x != null) {
        try {
          x.close();
        } catch (XMLStreamException e) {
          // nothing to report
        }
      }
    }
  }

  /** Answers every schema location from the bundle and remembers what it cannot answer. */
  private static final class Resolver implements LSResourceResolver {
    private final SchemaBundle bundle;
    private final Loaded loaded;
    @Nullable String missing;
    final Set<String> withoutLocation = new LinkedHashSet<>();

    Resolver(SchemaBundle bundle, Loaded loaded) {
      this.bundle = bundle;
      this.loaded = loaded;
    }

    @Override
    public @Nullable LSInput resolveResource(
        String type,
        @Nullable String namespaceUri,
        @Nullable String publicId,
        @Nullable String systemId,
        @Nullable String baseUri) {
      if (systemId == null || systemId.isEmpty()) {
        if (namespaceUri != null) {
          withoutLocation.add(namespaceUri);
        }
        return null;
      }
      String url = BundleUrls.resolve(baseUri, systemId);
      String key = url == null ? null : BundleUrls.key(url);
      byte[] bytes = key == null ? null : bundle.get(key);
      if (key == null || bytes == null) {
        if (missing == null) {
          missing = url == null ? systemId : url;
        }
        return null;
      }
      String id = BundleUrls.canonical(key);
      loaded.add(id, bytes);
      return new Input(id, bytes);
    }
  }

  /** The first error of the compiler; warnings are ignored (missing imports are found above). */
  private static final class FirstError implements ErrorHandler {
    @Nullable SAXParseException first;

    @Override
    public void warning(SAXParseException e) {
      // e.g. an import that could not be read: the resolver has recorded it
    }

    @Override
    public void error(SAXParseException e) throws SAXException {
      if (first == null) {
        first = e;
      }
      throw e;
    }

    @Override
    public void fatalError(SAXParseException e) throws SAXException {
      error(e);
    }
  }

  /** A schema's bytes that stop being readable when the thread is interrupted. */
  private static final class Guarded extends InputStream {
    private final ByteArrayInputStream in;

    Guarded(byte[] bytes) {
      this.in = new ByteArrayInputStream(bytes);
    }

    private void check() throws InterruptedIOException {
      if (Thread.currentThread().isInterrupted()) {
        throw new InterruptedIOException("compiling the schema set was interrupted");
      }
    }

    @Override
    public int read() throws IOException {
      check();
      return in.read();
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      check();
      return in.read(b, off, len);
    }
  }

  /** A schema from the bundle, under its canonical URL. */
  private static final class Input implements LSInput {
    private final String systemId;
    private final byte[] bytes;

    Input(String systemId, byte[] bytes) {
      this.systemId = systemId;
      this.bytes = bytes;
    }

    @Override
    public @Nullable Reader getCharacterStream() {
      return null;
    }

    @Override
    public void setCharacterStream(@Nullable Reader characterStream) {
      throw new UnsupportedOperationException();
    }

    @Override
    public InputStream getByteStream() {
      return new Guarded(bytes);
    }

    @Override
    public void setByteStream(@Nullable InputStream byteStream) {
      throw new UnsupportedOperationException();
    }

    @Override
    public @Nullable String getStringData() {
      return null;
    }

    @Override
    public void setStringData(@Nullable String stringData) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String getSystemId() {
      return systemId;
    }

    @Override
    public void setSystemId(@Nullable String systemId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public @Nullable String getPublicId() {
      return null;
    }

    @Override
    public void setPublicId(@Nullable String publicId) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String getBaseURI() {
      return systemId;
    }

    @Override
    public void setBaseURI(@Nullable String baseUri) {
      throw new UnsupportedOperationException();
    }

    @Override
    public @Nullable String getEncoding() {
      return null;
    }

    @Override
    public void setEncoding(@Nullable String encoding) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean getCertifiedText() {
      return false;
    }

    @Override
    public void setCertifiedText(boolean certifiedText) {
      throw new UnsupportedOperationException();
    }
  }
}
