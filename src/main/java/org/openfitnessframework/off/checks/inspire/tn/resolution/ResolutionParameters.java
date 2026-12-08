package org.openfitnessframework.off.checks.inspire.tn.resolution;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.evidence.JsonOut;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlReader;
import org.openfitnessframework.off.checks.inspire.tn.gml.IdentifierRule;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * The resolution parameters of a statement: {@code fragmentScope}, {@code internalUriPrefixes} and
 * {@code identifierRules}, with the same names and meaning in every definition that resolves
 * references (PROJ-7, PROJ-8).
 *
 * @param fragmentScope where {@code #id} references look, {@link FragmentScope#FILE} by default
 * @param internalUriPrefixes the prefixes that make an absolute reference internal, in the order
 *     given; empty if the parameter is absent
 * @param identifierRules the identifier rules as given, in order; empty if the parameter is absent
 */
public record ResolutionParameters(
    FragmentScope fragmentScope,
    List<String> internalUriPrefixes,
    List<IdentifierRuleParameter> identifierRules) {

  /** The parameter {@code fragmentScope}. */
  public static final String FRAGMENT_SCOPE = "fragmentScope";

  /** The parameter {@code internalUriPrefixes}. */
  public static final String INTERNAL_URI_PREFIXES = "internalUriPrefixes";

  /** The parameter {@code identifierRules}. */
  public static final String IDENTIFIER_RULES = "identifierRules";

  /** The defaults: scope {@code file}, no prefixes, no rules. */
  public static final ResolutionParameters DEFAULTS =
      new ResolutionParameters(FragmentScope.FILE, List.of(), List.of());

  /** Checks and copies the components. */
  public ResolutionParameters {
    Objects.requireNonNull(fragmentScope, "fragmentScope");
    internalUriPrefixes = List.copyOf(internalUriPrefixes);
    identifierRules = List.copyOf(identifierRules);
  }

  /**
   * One element of {@code identifierRules}, as given.
   *
   * @param property the property element, a direct child of the object
   * @param parts the elements inside the property whose values are read
   * @param template the template with {@code {localName}} placeholders
   */
  public record IdentifierRuleParameter(QName property, List<QName> parts, String template) {

    /** Checks and copies the components. */
    public IdentifierRuleParameter {
      Objects.requireNonNull(property, "property");
      parts = List.copyOf(parts);
      Objects.requireNonNull(template, "template");
    }

    /**
     * The rule, if PROJ-4 accepts it.
     *
     * @return the rule, or {@code null} if it is invalid (a placeholder names no part, two parts
     *     share a local name, unmatched braces or no placeholder)
     */
    public @Nullable IdentifierRule rule() {
      try {
        return IdentifierRule.of(property, parts, template);
      } catch (IllegalArgumentException e) {
        return null;
      }
    }
  }

  /**
   * Reads the three members from a statement's parameters; absent members take their defaults. The
   * engine has validated the parameters against the parameter schema, so another shape is a
   * programming error.
   *
   * @param parameters the statement's parameters
   * @return the parameters
   * @throws IllegalArgumentException if a member does not match the parameter schema
   */
  public static ResolutionParameters read(JsonObject parameters) {
    FragmentScope scope = FragmentScope.FILE;
    JsonValue s = parameters.members().get(FRAGMENT_SCOPE);
    if (s != null) {
      FragmentScope named = s instanceof JsonString str ? FragmentScope.of(str.value()) : null;
      if (named == null) {
        throw new IllegalArgumentException("fragmentScope must be file or snapshot");
      }
      scope = named;
    }
    List<String> prefixes = new ArrayList<>();
    JsonValue p = parameters.members().get(INTERNAL_URI_PREFIXES);
    if (p != null) {
      for (JsonValue v : nonEmptyArray(p, INTERNAL_URI_PREFIXES)) {
        if (!(v instanceof JsonString str) || str.value().isEmpty()) {
          throw new IllegalArgumentException("a prefix must be a non-empty string");
        }
        prefixes.add(str.value());
      }
    }
    List<IdentifierRuleParameter> rules = new ArrayList<>();
    JsonValue r = parameters.members().get(IDENTIFIER_RULES);
    if (r != null) {
      for (JsonValue v : nonEmptyArray(r, IDENTIFIER_RULES)) {
        if (!(v instanceof JsonObject rule)) {
          throw new IllegalArgumentException("an identifier rule must be an object");
        }
        List<QName> parts = new ArrayList<>();
        JsonValue partsValue = rule.members().get("parts");
        if (partsValue == null) {
          throw new IllegalArgumentException("an identifier rule needs parts");
        }
        for (JsonValue part : nonEmptyArray(partsValue, "parts")) {
          parts.add(elementName(part));
        }
        if (!(rule.members().get("template") instanceof JsonString template)) {
          throw new IllegalArgumentException("an identifier rule needs a template");
        }
        rules.add(
            new IdentifierRuleParameter(
                elementName(rule.members().get("property")), parts, template.value()));
      }
    }
    return new ResolutionParameters(scope, prefixes, rules);
  }

  /**
   * Reads an element name: an object with {@code namespace} and a non-empty {@code localName}.
   *
   * @param value the value
   * @return the name
   * @throws IllegalArgumentException if the value is not an element name
   */
  public static QName elementName(@Nullable JsonValue value) {
    if (value instanceof JsonObject o
        && o.members().get("namespace") instanceof JsonString namespace
        && o.members().get("localName") instanceof JsonString local
        && !local.value().isEmpty()) {
      return new QName(namespace.value(), local.value());
    }
    throw new IllegalArgumentException("an element name needs namespace and localName");
  }

  private static List<JsonValue> nonEmptyArray(JsonValue value, String name) {
    if (!(value instanceof JsonArray array) || array.elements().isEmpty()) {
      throw new IllegalArgumentException(name + " must be a non-empty array");
    }
    return array.elements();
  }

  /**
   * The index of the first identifier rule PROJ-4 rejects.
   *
   * @return the 0-based index, or -1 if every rule is valid
   */
  public int firstInvalidRule() {
    for (int i = 0; i < identifierRules.size(); i++) {
      if (identifierRules.get(i).rule() == null) {
        return i;
      }
    }
    return -1;
  }

  /**
   * The reader that indexes the identifiers of these rules.
   *
   * @return the reader
   * @throws IllegalStateException if a rule is invalid ({@link #firstInvalidRule()})
   */
  public GmlReader reader() {
    List<IdentifierRule> rules = new ArrayList<>();
    for (IdentifierRuleParameter p : identifierRules) {
      IdentifierRule rule = p.rule();
      if (rule == null) {
        throw new IllegalStateException("an identifier rule is invalid");
      }
      rules.add(rule);
    }
    return GmlReader.withRules(rules);
  }

  /**
   * Whether an absolute reference is internal: its value starts with one of the prefixes (exact
   * comparison).
   *
   * @param value the value without surrounding whitespace
   * @return {@code true} if internal
   */
  public boolean isInternal(String value) {
    for (String prefix : internalUriPrefixes) {
      if (value.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Writes the effective parameters as members of the open object: {@code fragmentScope}, {@code
   * internalUriPrefixes} and {@code identifierRules} (empty arrays when absent).
   *
   * @param out the writer, inside an object
   * @throws IOException if writing fails
   */
  public void write(JsonOut out) throws IOException {
    out.member(FRAGMENT_SCOPE, fragmentScope.json());
    out.name(INTERNAL_URI_PREFIXES).beginArray();
    for (String prefix : internalUriPrefixes) {
      out.value(prefix);
    }
    out.endArray();
    out.name(IDENTIFIER_RULES).beginArray();
    for (IdentifierRuleParameter rule : identifierRules) {
      out.beginObject();
      out.name("property");
      writeName(out, rule.property());
      out.name("parts").beginArray();
      for (QName part : rule.parts()) {
        writeName(out, part);
      }
      out.endArray();
      out.member("template", rule.template());
      out.endObject();
    }
    out.endArray();
  }

  /**
   * Writes an element name as an object with {@code namespace} and {@code localName}.
   *
   * @param out the writer
   * @param name the name
   * @throws IOException if writing fails
   */
  public static void writeName(JsonOut out, QName name) throws IOException {
    out.beginObject();
    out.member("namespace", name.getNamespaceURI());
    out.member("localName", name.getLocalPart());
    out.endObject();
  }
}
