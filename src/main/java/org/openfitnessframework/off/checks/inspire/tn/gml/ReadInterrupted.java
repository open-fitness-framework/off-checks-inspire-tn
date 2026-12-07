package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.InterruptedIOException;

/** Thrown through the XML parser when the reading thread was interrupted. */
final class ReadInterrupted extends InterruptedIOException {

  private static final long serialVersionUID = 1L;

  ReadInterrupted() {
    super("reading was interrupted");
  }
}
