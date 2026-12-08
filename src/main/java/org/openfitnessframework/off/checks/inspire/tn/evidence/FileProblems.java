package org.openfitnessframework.off.checks.inspire.tn.evidence;

import org.openfitnessframework.off.checks.inspire.tn.gml.Limit;
import org.openfitnessframework.off.checks.inspire.tn.gml.ReadingProblem;

/** The fixed English group messages of the reading problems that stop reading a file. */
public final class FileProblems {

  private FileProblems() {}

  /**
   * The message of a reading problem; never file content.
   *
   * @param problem the problem
   * @return the message
   */
  public static String message(ReadingProblem problem) {
    return switch (problem.code()) {
      case XML_NOT_WELL_FORMED -> "The file is not well-formed XML.";
      case ENCODING_ERROR ->
          "The file cannot be decoded: bytes invalid in its encoding, an unsupported encoding, or"
              + " a byte order mark that contradicts the declared encoding.";
      case DTD_NOT_ALLOWED -> "The file has a DOCTYPE declaration, which is not allowed.";
      case LIMIT_EXCEEDED -> {
        Limit limit = problem.limit();
        yield limit == null
            ? "A reading limit is exceeded."
            : "A reading limit is exceeded: "
                + limit.description()
                + " above "
                + limit.value()
                + ".";
      }
      default -> "The file cannot be read.";
    };
  }
}
