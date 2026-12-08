package org.openfitnessframework.off.checks.inspire.tn.resolution;

import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * The resolution of one reference.
 *
 * @param kind the class
 * @param code the code for {@link ResolutionClass#UNRESOLVED}, {@link ResolutionClass#INVALID} and
 *     {@link ResolutionClass#NOT_ASSESSABLE}, otherwise {@code null}
 * @param target the number of the object found for {@link ResolutionClass#RESOLVED} and {@link
 *     ResolutionCode#WRONG_TARGET_TYPE}, otherwise -1
 * @param element the element name of that object, otherwise {@code null}
 */
public record Resolution(
    ResolutionClass kind, @Nullable ResolutionCode code, int target, @Nullable QName element) {

  /** Checks the components. */
  public Resolution {
    Objects.requireNonNull(kind, "kind");
    if ((code == null) != (kind == ResolutionClass.RESOLVED || kind == ResolutionClass.EXTERNAL)) {
      throw new IllegalArgumentException("a code is given exactly for the failing classes");
    }
    if ((target >= 0) != (element != null)) {
      throw new IllegalArgumentException("a target has an element name");
    }
  }

  static final Resolution EXTERNAL = new Resolution(ResolutionClass.EXTERNAL, null, -1, null);
  static final Resolution INVALID =
      new Resolution(ResolutionClass.INVALID, ResolutionCode.INVALID_REFERENCE, -1, null);
  static final Resolution NOT_ASSESSABLE =
      new Resolution(
          ResolutionClass.NOT_ASSESSABLE, ResolutionCode.TARGET_NOT_ASSESSABLE, -1, null);

  static Resolution unresolved(ResolutionCode code) {
    return new Resolution(ResolutionClass.UNRESOLVED, code, -1, null);
  }

  static Resolution wrongType(int target, QName element) {
    return new Resolution(
        ResolutionClass.UNRESOLVED, ResolutionCode.WRONG_TARGET_TYPE, target, element);
  }

  static Resolution resolved(int target, QName element) {
    return new Resolution(ResolutionClass.RESOLVED, null, target, element);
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
