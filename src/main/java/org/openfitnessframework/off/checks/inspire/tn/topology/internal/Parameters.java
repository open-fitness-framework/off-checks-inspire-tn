package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.xml.namespace.QName;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionParameters;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * The parameters of a statement (AC-2).
 *
 * @param linkTypes the element names of links, in the order given
 * @param nodeTypes the element names of nodes, in the order given
 * @param tolerance the tolerance value in metres, greater than 0, exactly as the decimal string
 * @param unit the tolerance's unit ({@value #METRE})
 * @param projectedCrs the profile's projected CRS URIs, in the order given; empty if absent
 * @param resolution the resolution parameters shared with PROJ-7
 */
record Parameters(
    List<QName> linkTypes,
    List<QName> nodeTypes,
    BigDecimal tolerance,
    String unit,
    List<String> projectedCrs,
    ResolutionParameters resolution) {

  /** The only unit of the tolerance. */
  static final String METRE = "http://qudt.org/vocab/unit/M";

  /** Checks and copies the components. */
  Parameters {
    linkTypes = List.copyOf(linkTypes);
    nodeTypes = List.copyOf(nodeTypes);
    Objects.requireNonNull(tolerance, "tolerance");
    Objects.requireNonNull(unit, "unit");
    projectedCrs = List.copyOf(projectedCrs);
    Objects.requireNonNull(resolution, "resolution");
  }

  /**
   * Reads the parameters. The engine has validated them against the parameter schema, so another
   * shape is a programming error.
   *
   * @param parameters the statement's parameters
   * @return the parameters
   * @throws IllegalArgumentException if the parameters do not match the parameter schema
   */
  static Parameters read(JsonObject parameters) {
    List<QName> links = names(parameters.members().get("linkTypes"), "linkTypes");
    List<QName> nodes = names(parameters.members().get("nodeTypes"), "nodeTypes");
    if (!(parameters.members().get("tolerance") instanceof JsonObject tolerance)
        || !(tolerance.members().get("value") instanceof JsonString value)
        || !(tolerance.members().get("unit") instanceof JsonString unit)) {
      throw new IllegalArgumentException("tolerance needs a value and a unit");
    }
    BigDecimal v = decimal(value.value());
    if (v.signum() <= 0 || !unit.value().equals(METRE)) {
      throw new IllegalArgumentException("tolerance must be a positive number of metres");
    }
    List<String> projected = new ArrayList<>();
    JsonValue p = parameters.members().get("projectedCrs");
    if (p != null) {
      if (!(p instanceof JsonArray array) || array.elements().isEmpty()) {
        throw new IllegalArgumentException("projectedCrs must be a non-empty array");
      }
      for (JsonValue e : array.elements()) {
        if (!(e instanceof JsonString s)) {
          throw new IllegalArgumentException("a projected CRS must be a string");
        }
        projected.add(s.value());
      }
    }
    return new Parameters(
        links, nodes, v, unit.value(), projected, ResolutionParameters.read(parameters));
  }

  /** OFF decimal notation: no sign, no exponent, no leading zeros, digits after a point. */
  private static final java.util.regex.Pattern DECIMAL =
      java.util.regex.Pattern.compile("(0|[1-9][0-9]*)(\\.[0-9]+)?");

  /**
   * Reads a tolerance value written as an OFF decimal string, for example {@code "0.5"}.
   *
   * @param text the string
   * @return its exact value
   * @throws IllegalArgumentException if the string is not in decimal notation
   */
  static BigDecimal decimal(String text) {
    if (!DECIMAL.matcher(text).matches()) {
      throw new IllegalArgumentException("tolerance value must be a decimal string");
    }
    return new BigDecimal(text);
  }

  private static List<QName> names(
      @org.jspecify.annotations.Nullable JsonValue value, String name) {
    if (!(value instanceof JsonArray array) || array.elements().isEmpty()) {
      throw new IllegalArgumentException(name + " must be a non-empty array");
    }
    List<QName> names = new ArrayList<>();
    for (JsonValue v : array.elements()) {
      names.add(ResolutionParameters.elementName(v));
    }
    return names;
  }

  /**
   * The index of the first {@code projectedCrs} entry that is not a projected CRS this check can
   * use: not in an accepted form, or a built-in geographic CRS.
   *
   * @return the 0-based index, or -1 if every entry is usable
   */
  int firstInvalidProjectedCrs() {
    for (int i = 0; i < projectedCrs.size(); i++) {
      int code = Crs.code(projectedCrs.get(i));
      if (code < 0 || Crs.ellipsoid(code) != null) {
        return i;
      }
    }
    return -1;
  }

  /**
   * The EPSG codes of {@code projectedCrs}.
   *
   * @return the codes of the usable entries
   */
  List<Integer> projectedCodes() {
    List<Integer> codes = new ArrayList<>();
    for (String uri : projectedCrs) {
      int code = Crs.code(uri);
      if (code >= 0 && !codes.contains(code)) {
        codes.add(code);
      }
    }
    return codes;
  }
}
