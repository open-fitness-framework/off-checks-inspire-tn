package org.openfitnessframework.off.checks.inspire.tn.reference.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionParameters;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * One element of the parameter {@code properties}.
 *
 * @param property the property's namespace and local name
 * @param featureTypes the names the nearest enclosing object must have, in the order given, or
 *     {@code null} for any
 * @param targetTypes the names a target may have, in the order given, or {@code null} for any
 */
record Entry(
    QName property, @Nullable List<QName> featureTypes, @Nullable List<QName> targetTypes) {

  /** The parameter. */
  static final String PROPERTIES = "properties";

  /** Checks and copies the components. */
  Entry {
    Objects.requireNonNull(property, "property");
    if (featureTypes != null) {
      featureTypes = List.copyOf(featureTypes);
    }
    if (targetTypes != null) {
      targetTypes = List.copyOf(targetTypes);
    }
  }

  /**
   * Reads the entries in the order given. The engine has validated the parameters against the
   * parameter schema, so another shape is a programming error.
   *
   * @param parameters the statement's parameters
   * @return the entries
   * @throws IllegalArgumentException if the parameters do not match the parameter schema
   */
  static List<Entry> read(JsonObject parameters) {
    if (!(parameters.members().get(PROPERTIES) instanceof JsonArray array)
        || array.elements().isEmpty()) {
      throw new IllegalArgumentException("parameter properties must be a non-empty array");
    }
    List<Entry> entries = new ArrayList<>();
    for (JsonValue v : array.elements()) {
      if (!(v instanceof JsonObject o)) {
        throw new IllegalArgumentException("an entry must be an object");
      }
      entries.add(
          new Entry(
              ResolutionParameters.elementName(o.members().get("property")),
              names(o.members().get("featureTypes")),
              names(o.members().get("targetTypes"))));
    }
    return List.copyOf(entries);
  }

  private static @Nullable List<QName> names(@Nullable JsonValue value) {
    if (value == null) {
      return null;
    }
    if (!(value instanceof JsonArray array) || array.elements().isEmpty()) {
      throw new IllegalArgumentException("a list of element names must be a non-empty array");
    }
    List<QName> names = new ArrayList<>();
    for (JsonValue v : array.elements()) {
      names.add(ResolutionParameters.elementName(v));
    }
    return names;
  }

  /**
   * Whether an element of the property is selected, given its nearest enclosing object.
   *
   * @param enclosing the name of the nearest enclosing object, or {@code null} if there is none
   * @return {@code true} if selected
   */
  boolean selects(@Nullable QName enclosing) {
    List<QName> types = featureTypes;
    return types == null || (enclosing != null && types.contains(enclosing));
  }

  /**
   * Whether this entry and another could select the same element.
   *
   * @param other the other entry
   * @return {@code true} if they overlap
   */
  boolean overlaps(Entry other) {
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

  /**
   * The first pair of entries that overlap.
   *
   * @param entries the entries
   * @return the indexes of the pair, or {@code null} if none overlap
   */
  static int @Nullable [] firstOverlap(List<Entry> entries) {
    for (int i = 0; i < entries.size(); i++) {
      for (int j = i + 1; j < entries.size(); j++) {
        if (entries.get(i).overlaps(entries.get(j))) {
          return new int[] {i, j};
        }
      }
    }
    return null;
  }
}
