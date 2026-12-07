package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A reading problem. It never carries element text or attribute values other than {@code gml:id}
 * values, and its {@link #message()} never contains file content.
 *
 * @param code the code
 * @param file the snapshot-relative path of the file
 * @param line the 1-based line, or 0 if unknown
 * @param column the 1-based column, or 0 if unknown
 * @param limit the exceeded limit for {@link ProblemCode#LIMIT_EXCEEDED}, otherwise {@code null}
 * @param gmlId the {@code gml:id} for {@link ProblemCode#INVALID_GML_ID} and {@link
 *     ProblemCode#DUPLICATE_GML_ID}, otherwise {@code null}
 * @param firstLine for {@link ProblemCode#DUPLICATE_GML_ID} the line of the first occurrence,
 *     otherwise 0
 * @param firstColumn for {@link ProblemCode#DUPLICATE_GML_ID} the column of the first occurrence,
 *     otherwise 0
 */
public record ReadingProblem(
    ProblemCode code,
    String file,
    int line,
    int column,
    @Nullable Limit limit,
    @Nullable String gmlId,
    int firstLine,
    int firstColumn) {

  /** Checks the components. */
  public ReadingProblem {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(file, "file");
    if (line < 0 || column < 0 || firstLine < 0 || firstColumn < 0) {
      throw new IllegalArgumentException("line and column must not be negative");
    }
    if ((code == ProblemCode.LIMIT_EXCEEDED) != (limit != null)) {
      throw new IllegalArgumentException("a limit belongs to LIMIT_EXCEEDED only");
    }
  }

  /**
   * A problem without limit, id and first occurrence.
   *
   * @param code the code
   * @param file the snapshot-relative path
   * @param line the line, or 0
   * @param column the column, or 0
   * @return the problem
   */
  static ReadingProblem of(ProblemCode code, String file, int line, int column) {
    return new ReadingProblem(code, file, line, column, null, null, 0, 0);
  }

  /**
   * Whether line and column are known.
   *
   * @return {@code true} if the problem has a location
   */
  public boolean hasLocation() {
    return line > 0;
  }

  /**
   * A message built from the code, the file path, numbers, the limit and (for duplicates) the
   * {@code gml:id}; never element text, other attribute values or file content.
   *
   * @return the message
   */
  public String message() {
    StringBuilder sb = new StringBuilder().append(code).append(" in ").append(file);
    if (hasLocation()) {
      sb.append(" at line ").append(line).append(", column ").append(column);
    }
    if (limit != null) {
      sb.append(": ").append(limit.description()).append(" above ").append(limit.value());
    }
    if (code == ProblemCode.DUPLICATE_GML_ID && gmlId != null) {
      sb.append(": gml:id ").append(gmlId);
      if (firstLine > 0) {
        sb.append(" first used at line ").append(firstLine).append(", column ").append(firstColumn);
      }
    }
    return sb.toString();
  }
}
