package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.util.List;
import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * One binding of the parameter {@code bindings}: a property bound to a codelist snapshot.
 *
 * @param property the property's namespace and local name
 * @param featureTypes the names of the objects the property must be a direct child of, in the order
 *     given, or {@code null} for any element with the property's name
 * @param codelist the codelist snapshot
 * @param extensionValues how codes outside an extensible codelist count
 * @param voidValues how void values count
 */
record Binding(
    QName property,
    @Nullable List<QName> featureTypes,
    ArtifactRef codelist,
    Counting extensionValues,
    Counting voidValues) {

  /** Checks and copies the components. */
  Binding {
    Objects.requireNonNull(property, "property");
    Objects.requireNonNull(codelist, "codelist");
    Objects.requireNonNull(extensionValues, "extensionValues");
    Objects.requireNonNull(voidValues, "voidValues");
    if (featureTypes != null) {
      featureTypes = List.copyOf(featureTypes);
    }
  }

  /**
   * Whether an element of the property with this parent object is bound by this binding.
   *
   * @param parentObject the name of the element's parent if it is an object, else {@code null}
   * @return {@code true} if bound
   */
  boolean binds(@Nullable QName parentObject) {
    List<QName> types = featureTypes;
    return types == null || (parentObject != null && types.contains(parentObject));
  }

  /**
   * Whether this binding and another could bind the same element.
   *
   * @param other the other binding
   * @return {@code true} if they overlap
   */
  boolean overlaps(Binding other) {
    if (!property.equals(other.property)) {
      return false;
    }
    List<QName> mine = featureTypes;
    List<QName> theirs = other.featureTypes;
    if (mine == null || theirs == null) {
      return true;
    }
    for (QName t : mine) {
      if (theirs.contains(t)) {
        return true;
      }
    }
    return false;
  }
}
