package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;

/**
 * The result of one listed file.
 *
 * @param path the snapshot-relative path, {@code /} as separator
 * @param outcome the outcome
 */
public record FileResult(String path, FileOutcome outcome) {

  /** Checks the components. */
  public FileResult {
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(outcome, "outcome");
  }
}
