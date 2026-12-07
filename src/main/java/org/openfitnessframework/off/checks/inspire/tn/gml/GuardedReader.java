package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * The character stream between the bytes of a file and the XML parser. It decodes strictly, and
 * while the characters pass through it refuses a {@code DOCTYPE}, enforces the fixed {@link
 * Limit}s, records where every start tag begins and watches for interruption. A problem stops the
 * stream: the characters before it are still delivered, the next read throws {@link StopReading}.
 *
 * <p>Lines and columns are 1-based and count code points; CR LF and a lone CR are one line break.
 */
final class GuardedReader extends Reader {

  private static final int BUFFER = 16 * 1024;

  private static final int TEXT = 0;
  private static final int LT = 1;
  private static final int START_NAME = 2;
  private static final int TAG_SPACE = 3;
  private static final int ATTR_NAME = 4;
  private static final int ATTR_AFTER_NAME = 5;
  private static final int ATTR_AFTER_EQ = 6;
  private static final int ATTR_VALUE = 7;
  private static final int TAG_SLASH = 8;
  private static final int END_TAG = 9;
  private static final int BANG = 10;
  private static final int COMMENT = 11;
  private static final int CDATA = 12;
  private static final int PI = 13;
  private static final int DECL = 14;

  /** Longest entity or character reference counted as one character. */
  private static final int MAX_REFERENCE = 32;

  private final InputStream in;
  private final CharsetDecoder decoder;
  private final ByteBuffer bytes = ByteBuffer.allocate(BUFFER);
  private final CharBuffer chars = CharBuffer.allocate(BUFFER);
  private boolean endOfInput;
  private boolean finished;
  private boolean decodeError;
  private @Nullable IOException pending;

  // position of the next character
  private int line = 1;
  private int column = 1;
  private boolean previousCr;
  private boolean previousHigh;

  // scanner
  private int state = TEXT;
  private int depth;
  private int markupLine;
  private int markupColumn;
  private long nodeLength;
  private int nodeLine;
  private int nodeColumn;
  private boolean inReference;
  private int referenceLength;
  private int namePartLength;
  private int nameLength;
  private final StringBuilder nameHead = new StringBuilder();
  private int nameLine;
  private int nameColumn;
  private int attributes;
  private char quote;
  private int markers;
  private final StringBuilder keyword = new StringBuilder();

  // start tag positions not yet taken by the parser's events
  private int[] tags = new int[64];
  private int tagHead;
  private int tagTail;

  /** Line of the start tag taken last by {@link #takeStartTag()}. */
  int tagLine;

  /** Column of the start tag taken last by {@link #takeStartTag()}. */
  int tagColumn;

  /**
   * A guarded stream over the bytes of a file.
   *
   * @param in the bytes, positioned after the byte order mark
   * @param charset the encoding
   */
  GuardedReader(InputStream in, Charset charset) {
    this.in = in;
    this.decoder =
        charset
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
    chars.flip();
  }

  /**
   * Takes the position of the next start tag the parser reports, into {@link #tagLine} and {@link
   * #tagColumn}; both are 0 if none is known.
   */
  void takeStartTag() {
    if (tagHead == tagTail) {
      tagLine = 0;
      tagColumn = 0;
      return;
    }
    tagLine = tags[tagHead];
    tagColumn = tags[tagHead + 1];
    tagHead += 2;
    if (tagHead == tagTail) {
      tagHead = 0;
      tagTail = 0;
    }
  }

  private void pushStartTag(int tagLine, int tagColumn) {
    if (tagTail + 2 > tags.length) {
      if (tagHead > 0) {
        System.arraycopy(tags, tagHead, tags, 0, tagTail - tagHead);
        tagTail -= tagHead;
        tagHead = 0;
      }
      if (tagTail + 2 > tags.length) {
        tags = Arrays.copyOf(tags, tags.length * 2);
      }
    }
    tags[tagTail++] = tagLine;
    tags[tagTail++] = tagColumn;
  }

  @Override
  public int read(char[] destination, int offset, int length) throws IOException {
    if (pending != null) {
      throw pending;
    }
    if (length == 0) {
      return 0;
    }
    if (!chars.hasRemaining()) {
      if (!finished) {
        fill();
      }
      if (!chars.hasRemaining()) {
        if (decodeError) {
          pending = new StopReading(ProblemCode.ENCODING_ERROR, null, line, column);
          throw pending;
        }
        return -1;
      }
    }
    int n = Math.min(length, chars.remaining());
    int start = chars.position();
    char[] buffer = chars.array();
    int i = 0;
    while (i < n) {
      StopReading problem = scan(buffer[start + i]);
      if (problem != null) {
        pending = problem;
        break;
      }
      i++;
    }
    System.arraycopy(buffer, start, destination, offset, i);
    chars.position(start + i);
    if (i == 0 && pending != null) {
      throw pending;
    }
    return i;
  }

  private void fill() throws IOException {
    if (Thread.currentThread().isInterrupted()) {
      throw new ReadInterrupted();
    }
    chars.clear();
    try {
      while (true) {
        if (!endOfInput) {
          int n = in.read(bytes.array(), bytes.position(), bytes.remaining());
          if (n < 0) {
            endOfInput = true;
          } else {
            bytes.position(bytes.position() + n);
          }
        }
        bytes.flip();
        CoderResult result = decoder.decode(bytes, chars, endOfInput);
        bytes.compact();
        if (result.isError()) {
          decodeError = true;
          finished = true;
          break;
        }
        if (endOfInput) {
          decoder.flush(chars);
          finished = true;
          break;
        }
        if (chars.position() > 0) {
          break;
        }
      }
    } catch (ClosedByInterruptException | InterruptedIOException e) {
      throw new ReadInterrupted();
    } catch (IOException e) {
      if (Thread.currentThread().isInterrupted()) {
        throw new ReadInterrupted();
      }
      throw new StopReading(ProblemCode.FILE_UNREADABLE, null, line, column);
    } finally {
      chars.flip();
    }
  }

  /**
   * Closes the bytes; the parser calls this at the end of the document, a failure changes nothing.
   */
  @Override
  public void close() {
    try {
      in.close();
    } catch (IOException e) {
      // everything has been read
    }
  }

  /** Scans one character; returns the problem it causes, or null. Advances the position. */
  private @Nullable StopReading scan(char c) {
    boolean low = previousHigh && Character.isLowSurrogate(c);
    int weight = low || (previousCr && c == '\n') ? 0 : 1;
    StopReading problem = step(c, weight);
    if (problem != null) {
      return problem;
    }
    if (c == '\n') {
      if (!previousCr) {
        line++;
      }
      column = 1;
    } else if (c == '\r') {
      line++;
      column = 1;
    } else if (!low) {
      column++;
    }
    previousCr = c == '\r';
    previousHigh = Character.isHighSurrogate(c);
    return null;
  }

  private @Nullable StopReading step(char c, int weight) {
    return switch (state) {
      case TEXT -> inText(c, weight);
      case LT -> afterLt(c, weight);
      case START_NAME -> inStartName(c, weight);
      case TAG_SPACE -> inTag(c, weight);
      case ATTR_NAME -> inAttributeName(c, weight);
      case ATTR_AFTER_NAME -> afterAttributeName(c, weight);
      case ATTR_AFTER_EQ -> afterEquals(c, weight);
      case ATTR_VALUE -> inAttributeValue(c, weight);
      case TAG_SLASH -> afterSlash(c, weight);
      case END_TAG -> inEndTag(c, weight);
      case BANG -> afterBang(c);
      case COMMENT, CDATA -> inCommentOrCdata(c, weight);
      case PI -> inProcessingInstruction(c, weight);
      default -> inDeclaration(c);
    };
  }

  private @Nullable StopReading inText(char c, int weight) {
    if (c == '<') {
      markupLine = line;
      markupColumn = column;
      nodeLength = 0;
      inReference = false;
      state = LT;
      return null;
    }
    if (nodeLength == 0) {
      nodeLine = line;
      nodeColumn = column;
    }
    return addToNode(referenceWeight(c, weight));
  }

  private @Nullable StopReading inStartName(char c, int weight) {
    if (Xml.isWhitespace(c)) {
      state = TAG_SPACE;
      return null;
    }
    if (c == '/') {
      state = TAG_SLASH;
      return null;
    }
    if (c == '>') {
      endStartTag(false);
      return null;
    }
    return namePart(c, weight);
  }

  private @Nullable StopReading afterAttributeName(char c, int weight) {
    if (Xml.isWhitespace(c)) {
      return null;
    }
    if (c == '=') {
      state = ATTR_AFTER_EQ;
      return null;
    }
    return inTag(c, weight);
  }

  private @Nullable StopReading afterEquals(char c, int weight) {
    if (Xml.isWhitespace(c)) {
      return null;
    }
    if (c == '"' || c == '\'') {
      quote = c;
      nodeLength = 0;
      nodeLine = nameLine;
      nodeColumn = nameColumn;
      inReference = false;
      state = ATTR_VALUE;
      return null;
    }
    return inTag(c, weight);
  }

  private @Nullable StopReading inAttributeValue(char c, int weight) {
    if (c == quote) {
      state = TAG_SPACE;
      return null;
    }
    return addToNode(referenceWeight(c, weight));
  }

  private @Nullable StopReading afterSlash(char c, int weight) {
    if (c == '>') {
      endStartTag(true);
      return null;
    }
    return inTag(c, weight);
  }

  private @Nullable StopReading inEndTag(char c, int weight) {
    if (c == '>') {
      depth = Math.max(0, depth - 1);
      state = TEXT;
      return null;
    }
    return Xml.isWhitespace(c) ? null : namePart(c, weight);
  }

  private @Nullable StopReading inCommentOrCdata(char c, int weight) {
    if (c == '>' && markers >= 2) {
      state = TEXT;
      return null;
    }
    markers = c == (state == COMMENT ? '-' : ']') ? markers + 1 : 0;
    // the closing "--" or "]]" is not content
    return addToNode(weight, Math.min(markers, 2));
  }

  private @Nullable StopReading inProcessingInstruction(char c, int weight) {
    if (c == '>' && markers == 1) {
      state = TEXT;
      return null;
    }
    markers = c == '?' ? 1 : 0;
    return addToNode(weight);
  }

  private @Nullable StopReading inDeclaration(char c) {
    if (c == '>') {
      state = TEXT;
    }
    return null;
  }

  private @Nullable StopReading afterLt(char c, int weight) {
    if (c == '/') {
      state = END_TAG;
      beginName(markupLine, markupColumn);
      return null;
    }
    if (c == '!') {
      state = BANG;
      keyword.setLength(0);
      return null;
    }
    if (c == '?') {
      state = PI;
      beginMarkupNode();
      return null;
    }
    if (depth + 1 > Limit.ELEMENT_DEPTH.value()) {
      return limit(Limit.ELEMENT_DEPTH, markupLine, markupColumn);
    }
    pushStartTag(markupLine, markupColumn);
    attributes = 0;
    state = START_NAME;
    beginName(markupLine, markupColumn);
    return step(c, weight);
  }

  private @Nullable StopReading afterBang(char c) {
    keyword.append(c);
    String k = keyword.toString();
    if (k.equals("--")) {
      state = COMMENT;
      beginMarkupNode();
    } else if (k.equals("[CDATA[")) {
      state = CDATA;
      beginMarkupNode();
    } else if (k.equals("DOCTYPE")) {
      return new StopReading(ProblemCode.DTD_NOT_ALLOWED, null, markupLine, markupColumn);
    } else if (!"--".startsWith(k) && !"[CDATA[".startsWith(k) && !"DOCTYPE".startsWith(k)) {
      state = c == '>' ? TEXT : DECL;
    }
    return null;
  }

  private void beginMarkupNode() {
    nodeLength = 0;
    nodeLine = markupLine;
    nodeColumn = markupColumn;
    markers = 0;
  }

  private @Nullable StopReading inTag(char c, int weight) {
    state = TAG_SPACE;
    if (Xml.isWhitespace(c)) {
      return null;
    }
    if (c == '/') {
      state = TAG_SLASH;
      return null;
    }
    if (c == '>') {
      endStartTag(false);
      return null;
    }
    state = ATTR_NAME;
    beginName(line, column);
    return inAttributeName(c, weight);
  }

  private @Nullable StopReading inAttributeName(char c, int weight) {
    if (Xml.isWhitespace(c) || c == '=' || c == '>' || c == '/') {
      StopReading problem = endAttributeName();
      if (problem != null) {
        return problem;
      }
      if (c == '=') {
        state = ATTR_AFTER_EQ;
        return null;
      }
      if (Xml.isWhitespace(c)) {
        state = ATTR_AFTER_NAME;
        return null;
      }
      return inTag(c, weight);
    }
    if (nameHead.length() < 6) {
      nameHead.append(c);
    }
    nameLength++;
    return namePart(c, weight);
  }

  private @Nullable StopReading endAttributeName() {
    String head = nameHead.toString();
    boolean namespaceDeclaration =
        (nameLength == 5 && head.equals("xmlns")) || head.equals("xmlns:");
    if (!namespaceDeclaration && ++attributes > Limit.ATTRIBUTES_PER_ELEMENT.value()) {
      return limit(Limit.ATTRIBUTES_PER_ELEMENT, nameLine, nameColumn);
    }
    return null;
  }

  private void beginName(int startLine, int startColumn) {
    nameLine = startLine;
    nameColumn = startColumn;
    namePartLength = 0;
    nameLength = 0;
    nameHead.setLength(0);
  }

  private @Nullable StopReading namePart(char c, int weight) {
    if (c == ':') {
      namePartLength = 0;
      return null;
    }
    namePartLength += weight;
    if (namePartLength > Limit.NAME_LENGTH.value()) {
      return limit(Limit.NAME_LENGTH, nameLine, nameColumn);
    }
    return null;
  }

  private void endStartTag(boolean empty) {
    if (!empty) {
      depth++;
    }
    state = TEXT;
    nodeLength = 0;
    inReference = false;
  }

  /**
   * The weight of a character in a value: a reference counts as the one character it stands for.
   */
  private int referenceWeight(char c, int weight) {
    if (inReference) {
      referenceLength++;
      if (c == ';') {
        inReference = false;
        return 0;
      }
      if (referenceLength > MAX_REFERENCE) {
        inReference = false;
        return weight;
      }
      return 0;
    }
    if (c == '&') {
      inReference = true;
      referenceLength = 0;
    }
    return weight;
  }

  private @Nullable StopReading addToNode(int weight) {
    return addToNode(weight, 0);
  }

  private @Nullable StopReading addToNode(int weight, int possibleEndMarker) {
    nodeLength += weight;
    if (nodeLength - possibleEndMarker > Limit.VALUE_LENGTH.value()) {
      return limit(Limit.VALUE_LENGTH, nodeLine, nodeColumn);
    }
    return null;
  }

  private static StopReading limit(Limit limit, int line, int column) {
    return new StopReading(ProblemCode.LIMIT_EXCEEDED, limit, line, column);
  }
}
