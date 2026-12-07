package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.io.IOException;
import java.io.Writer;

/**
 * A minimal streaming JSON writer with two-space indentation and a fixed member order, so that the
 * same content always gives the same bytes. It does not check the structure; its callers do.
 */
final class JsonOut {

  private final Writer out;
  private int depth;
  private boolean first = true;
  private boolean afterName;

  JsonOut(Writer out) {
    this.out = out;
  }

  JsonOut beginObject() throws IOException {
    value();
    out.write('{');
    depth++;
    first = true;
    return this;
  }

  JsonOut endObject() throws IOException {
    close('}');
    return this;
  }

  JsonOut beginArray() throws IOException {
    value();
    out.write('[');
    depth++;
    first = true;
    return this;
  }

  JsonOut endArray() throws IOException {
    close(']');
    return this;
  }

  JsonOut name(String name) throws IOException {
    separator();
    string(name);
    out.write(": ");
    afterName = true;
    return this;
  }

  JsonOut value(String value) throws IOException {
    value();
    string(value);
    return this;
  }

  JsonOut value(long value) throws IOException {
    value();
    out.write(Long.toString(value));
    return this;
  }

  JsonOut value(boolean value) throws IOException {
    value();
    out.write(value ? "true" : "false");
    return this;
  }

  /** A member with a string value. */
  JsonOut member(String name, String value) throws IOException {
    return name(name).value(value);
  }

  /** A member with a number value. */
  JsonOut member(String name, long value) throws IOException {
    return name(name).value(value);
  }

  /** A member with a boolean value. */
  JsonOut member(String name, boolean value) throws IOException {
    return name(name).value(value);
  }

  /** Ends the document with a newline. */
  void finish() throws IOException {
    out.write('\n');
  }

  private void close(char c) throws IOException {
    depth--;
    if (!first) {
      newline();
    }
    out.write(c);
    first = false;
  }

  private void value() throws IOException {
    if (afterName) {
      afterName = false;
      return;
    }
    if (depth > 0) {
      separator();
    }
  }

  private void separator() throws IOException {
    if (!first) {
      out.write(',');
    }
    first = false;
    newline();
  }

  private void newline() throws IOException {
    out.write('\n');
    for (int i = 0; i < depth; i++) {
      out.write("  ");
    }
  }

  private void string(String s) throws IOException {
    out.write('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> out.write("\\\"");
        case '\\' -> out.write("\\\\");
        case '\n' -> out.write("\\n");
        case '\r' -> out.write("\\r");
        case '\t' -> out.write("\\t");
        default -> {
          if (c < 0x20
              || c == 0x2028
              || c == 0x2029
              || (Character.isSurrogate(c) && !paired(s, i))) {
            out.write(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
          } else {
            out.write(c);
          }
        }
      }
    }
    out.write('"');
  }

  /** Whether the surrogate at {@code i} is part of a valid pair. */
  private static boolean paired(String s, int i) {
    char c = s.charAt(i);
    if (Character.isHighSurrogate(c)) {
      return i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1));
    }
    return i > 0 && Character.isHighSurrogate(s.charAt(i - 1));
  }
}
