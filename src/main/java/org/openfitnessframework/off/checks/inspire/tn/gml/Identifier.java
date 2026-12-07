package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * An identifier of an object, trimmed of leading and trailing XML whitespace and otherwise as
 * written.
 *
 * @param objectIndex the index of the object
 * @param codeSpace the {@code codeSpace} of a {@code gml:identifier}, or {@code null}
 * @param value the value
 * @param rule the index of the composite identifier rule it comes from, or -1 for {@code
 *     gml:identifier}
 */
public record Identifier(int objectIndex, @Nullable String codeSpace, String value, int rule) {

  /** Checks the components. */
  public Identifier {
    Objects.requireNonNull(value, "value");
  }

  /**
   * Whether it comes from a {@code gml:identifier}.
   *
   * @return {@code true} for {@code gml:identifier}, {@code false} for a composite rule
   */
  public boolean isGmlIdentifier() {
    return rule < 0;
  }
}
