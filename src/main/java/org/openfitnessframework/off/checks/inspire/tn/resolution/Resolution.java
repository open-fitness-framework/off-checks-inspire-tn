package org.openfitnessframework.off.checks.inspire.tn.resolution;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The resolution of one reference.
 *
 * @param kind the class
 * @param code the code for {@link ResolutionClass#UNRESOLVED}, {@link ResolutionClass#INVALID} and
 *     {@link ResolutionClass#NOT_ASSESSABLE}, otherwise {@code null}
 * @param target the index of the object found for {@link ResolutionClass#RESOLVED} and {@link
 *     ResolutionCode#WRONG_TARGET_TYPE}, otherwise -1
 */
public record Resolution(ResolutionClass kind, @Nullable ResolutionCode code, int target) {

  /** Checks the components. */
  public Resolution {
    Objects.requireNonNull(kind, "kind");
    if ((code == null) != (kind == ResolutionClass.RESOLVED || kind == ResolutionClass.EXTERNAL)) {
      throw new IllegalArgumentException("a code is given exactly for the failing classes");
    }
  }

  static final Resolution EXTERNAL = new Resolution(ResolutionClass.EXTERNAL, null, -1);
  static final Resolution INVALID =
      new Resolution(ResolutionClass.INVALID, ResolutionCode.INVALID_REFERENCE, -1);
  static final Resolution NOT_ASSESSABLE =
      new Resolution(ResolutionClass.NOT_ASSESSABLE, ResolutionCode.TARGET_NOT_ASSESSABLE, -1);

  static Resolution unresolved(ResolutionCode code, int target) {
    return new Resolution(ResolutionClass.UNRESOLVED, code, target);
  }

  static Resolution resolved(int target) {
    return new Resolution(ResolutionClass.RESOLVED, null, target);
  }

  /**
   * Whether the reference definitely fails: unresolved or invalid.
   *
   * @return {@code true} for a failure
   */
  public boolean fails() {
    return kind == ResolutionClass.UNRESOLVED || kind == ResolutionClass.INVALID;
  }
}
