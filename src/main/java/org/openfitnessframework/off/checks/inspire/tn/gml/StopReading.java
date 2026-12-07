package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import org.jspecify.annotations.Nullable;

/**
 * Thrown through the XML parser by the guarded character stream when reading has to stop at a
 * reading problem. Its message contains the code only.
 */
final class StopReading extends IOException {

  private static final long serialVersionUID = 1L;

  /** The problem code. */
  final ProblemCode code;

  /** The exceeded limit, or {@code null}. */
  final @Nullable Limit limit;

  /** The line, or 0. */
  final int line;

  /** The column, or 0. */
  final int column;

  StopReading(ProblemCode code, @Nullable Limit limit, int line, int column) {
    super(code.name());
    this.code = code;
    this.limit = limit;
    this.line = line;
    this.column = column;
  }
}
