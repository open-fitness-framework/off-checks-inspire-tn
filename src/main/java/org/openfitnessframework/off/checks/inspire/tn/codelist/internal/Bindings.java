package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.util.ArrayList;
import java.util.List;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * Reads the parameter {@code bindings}. The engine has validated the parameters against the
 * parameter schema before the check runs, so a parameter object of another shape is a programming
 * error ({@link IllegalArgumentException}), never a result.
 */
final class Bindings {

  /** The parameter. */
  static final String BINDINGS = "bindings";

  private Bindings() {}

  /**
   * Reads the bindings in the order given.
   *
   * @param parameters the statement's parameters
   * @return the bindings
   * @throws IllegalArgumentException if the parameters do not match the parameter schema
   */
  static List<Binding> read(JsonObject parameters) {
    if (!(parameters.members().get(BINDINGS) instanceof JsonArray array)
        || array.elements().isEmpty()) {
      throw new IllegalArgumentException("parameter bindings must be a non-empty array");
    }
    List<Binding> bindings = new ArrayList<>();
    for (JsonValue v : array.elements()) {
      if (!(v instanceof JsonObject b)) {
        throw new IllegalArgumentException("a binding must be an object");
      }
      bindings.add(binding(b));
    }
    return List.copyOf(bindings);
  }

  private static Binding binding(JsonObject b) {
    QName property = name(b.members().get("property"));
    List<QName> featureTypes = null;
    JsonValue types = b.members().get("featureTypes");
    if (types != null) {
      if (!(types instanceof JsonArray array) || array.elements().isEmpty()) {
        throw new IllegalArgumentException("featureTypes must be a non-empty array");
      }
      featureTypes = new ArrayList<>();
      for (JsonValue t : array.elements()) {
        featureTypes.add(name(t));
      }
    }
    JsonValue codelist = b.members().get("codelist");
    if (codelist == null) {
      throw new IllegalArgumentException("a binding needs a codelist");
    }
    Validation<ArtifactRef> ref = ArtifactRef.read(codelist);
    if (!ref.isValid()) {
      throw new IllegalArgumentException("codelist is not an ArtifactRef");
    }
    return new Binding(
        property,
        featureTypes,
        ref.value(),
        counting(b.members().get("extensionValues"), Counting.INVALID),
        counting(b.members().get("voidValues"), Counting.EXCLUDED));
  }

  private static QName name(@Nullable JsonValue value) {
    if (value instanceof JsonObject o
        && o.members().get("namespace") instanceof JsonString namespace
        && o.members().get("localName") instanceof JsonString local
        && !local.value().isEmpty()) {
      return new QName(namespace.value(), local.value());
    }
    throw new IllegalArgumentException("an element name needs namespace and localName");
  }

  private static Counting counting(@Nullable JsonValue value, Counting fallback) {
    if (value == null) {
      return fallback;
    }
    Counting c = value instanceof JsonString s ? Counting.of(s.value()) : null;
    if (c == null) {
      throw new IllegalArgumentException("not a counting value");
    }
    return c;
  }

  /**
   * The first pair of bindings that could bind the same element.
   *
   * @param bindings the bindings
   * @return the indexes of the pair, or {@code null} if no two bindings overlap
   */
  static int @Nullable [] firstOverlap(List<Binding> bindings) {
    for (int i = 0; i < bindings.size(); i++) {
      for (int j = i + 1; j < bindings.size(); j++) {
        if (bindings.get(i).overlaps(bindings.get(j))) {
          return new int[] {i, j};
        }
      }
    }
    return null;
  }
}
