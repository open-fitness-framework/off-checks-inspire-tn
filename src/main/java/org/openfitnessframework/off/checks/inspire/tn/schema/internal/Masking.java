package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks the validator's messages: every value taken from the data (element text, attribute value,
 * or a number derived from it) becomes {@value #VALUE}; element, attribute and type names and
 * values from the schema (patterns, enumerations, facet and fixed values) stay. Messages are
 * recognised by the English templates of the JDK's XML Schema implementation; a message that
 * matches none becomes {@value #VALUE} alone, so an unknown message never reaches the evidence.
 */
final class Masking {

  /** The placeholder of a masked value. */
  static final String VALUE = "{value}";

  /** The constraint of a message that matches no template. */
  static final String UNKNOWN = "unknown";

  /** How an argument of a template is treated. */
  enum Arg {
    /** A value from the data: masked. */
    DATA,
    /** A name (element, attribute, type, identity constraint) or a number from the schema: kept. */
    NAME,
    /** A value from the schema that may contain any character (pattern, enumeration): kept. */
    SCHEMA
  }

  /**
   * One message template.
   *
   * @param constraint the constraint identifier the message reports
   * @param text the English text with {@code {n}} placeholders
   * @param args the treatment of each argument by number
   */
  record Template(String constraint, String text, List<Arg> args) {

    /** The regular expression of the whole message, one group per placeholder occurrence. */
    Pattern pattern() {
      StringBuilder regex = new StringBuilder("^");
      Matcher m = PLACEHOLDER.matcher(text);
      int last = 0;
      while (m.find()) {
        regex.append(Pattern.quote(text.substring(last, m.start())));
        Arg arg = args.get(Integer.parseInt(m.group(1)));
        // a data value takes as much as it can: a value that imitates the template's text stays
        // in its argument, and the split is then proven against the element's values
        regex.append(
            switch (arg) {
              case NAME -> "([^']*?)";
              case DATA -> "(.*)";
              case SCHEMA -> "(.*?)";
            });
        last = m.end();
      }
      regex.append(Pattern.quote(text.substring(last))).append('$');
      return Pattern.compile(regex.toString(), Pattern.DOTALL);
    }

    /** The argument numbers of the placeholders, in the order they appear. */
    List<Integer> order() {
      List<Integer> order = new ArrayList<>();
      Matcher m = PLACEHOLDER.matcher(text);
      while (m.find()) {
        order.add(Integer.parseInt(m.group(1)));
      }
      return order;
    }
  }

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d)\\}");

  private static final Arg D = Arg.DATA;
  private static final Arg N = Arg.NAME;
  private static final Arg S = Arg.SCHEMA;

  /** The templates of the validation messages (JDK {@code XMLSchemaMessages}). */
  static final List<Template> TEMPLATES =
      List.of(
          t(
              "cvc-attribute.3",
              "The value '{2}' of attribute '{1}' on element '{0}' is not valid with respect to its"
                  + " type, '{3}'.",
              N,
              N,
              D,
              N),
          t(
              "cvc-attribute.4",
              "The value '{2}' of attribute '{1}' on element '{0}' is not valid with respect to its"
                  + " fixed {value constraint}. The attribute must have a value of '{3}'.",
              N,
              N,
              D,
              S),
          t(
              "cvc-complex-type.2.1",
              "Element '{0}' must have no character or element information item [children],"
                  + " because the type's content type is empty.",
              N),
          t(
              "cvc-complex-type.2.2",
              "Element '{0}' must have no element [children], and the value must be valid.",
              N),
          t(
              "cvc-complex-type.2.3",
              "Element '{0}' cannot have character [children], because the type's content type is"
                  + " element-only.",
              N),
          t(
              "cvc-complex-type.2.4.a",
              "Invalid content was found starting with element '{0}'. One of '{1}' is expected.",
              N,
              N),
          t(
              "cvc-complex-type.2.4.b",
              "The content of element '{0}' is not complete. One of '{1}' is expected.",
              N,
              N),
          t(
              "cvc-complex-type.2.4.c",
              "The matching wildcard is strict, but no declaration can be found for element '{0}'.",
              N),
          t(
              "cvc-complex-type.2.4.d",
              "Invalid content was found starting with element '{0}'. No child element is expected"
                  + " at this point.",
              N),
          t(
              "cvc-complex-type.2.4.d",
              "Invalid content was found starting with element '{0}'. No child element '{1}' is"
                  + " expected at this point.",
              N,
              N),
          t(
              "cvc-complex-type.2.4.e",
              "'{0}' can occur a maximum of '{2}' times in the current sequence. This limit was"
                  + " exceeded. At this point one of '{1}' is expected.",
              N,
              N,
              N),
          t(
              "cvc-complex-type.2.4.f",
              "'{0}' can occur a maximum of '{1}' times in the current sequence. This limit was"
                  + " exceeded. No child element is expected at this point.",
              N,
              N),
          t(
              "cvc-complex-type.2.4.g",
              "Invalid content was found starting with element '{0}'. '{1}' is expected to occur a"
                  + " minimum of '{2}' times in the current sequence. One more instance is required"
                  + " to satisfy this constraint.",
              N,
              N,
              N),
          t(
              "cvc-complex-type.2.4.h",
              "Invalid content was found starting with element '{0}'. '{1}' is expected to occur a"
                  + " minimum of '{2}' times in the current sequence. '{3}' more instances are"
                  + " required to satisfy this constraint.",
              N,
              N,
              N,
              N),
          t(
              "cvc-complex-type.2.4.i",
              "The content of element '{0}' is not complete. '{1}' is expected to occur a minimum"
                  + " of '{2}' times. One more instance is required to satisfy this constraint.",
              N,
              N,
              N),
          t(
              "cvc-complex-type.2.4.j",
              "The content of element '{0}' is not complete. '{1}' is expected to occur a minimum"
                  + " of '{2}' times. '{3}' more instances are required to satisfy this"
                  + " constraint.",
              N,
              N,
              N,
              N),
          t(
              "cvc-complex-type.3.1",
              "Value '{2}' of attribute '{1}' of element '{0}' is not valid with respect to the"
                  + " corresponding attribute use. Attribute '{1}' has a fixed value of '{3}'.",
              N,
              N,
              D,
              S),
          t(
              "cvc-complex-type.3.2.1",
              "Element '{0}' does not have an attribute wildcard for attribute '{1}'.",
              N,
              N),
          t(
              "cvc-complex-type.3.2.2",
              "Attribute '{1}' is not allowed to appear in element '{0}'.",
              N,
              N),
          t("cvc-complex-type.4", "Attribute '{1}' must appear on element '{0}'.", N, N),
          t(
              "cvc-complex-type.4",
              "Attribute '{1}' belonging to namespace '{2}', must appear on element '{0}'.",
              N,
              N,
              N),
          t(
              "cvc-complex-type.5.1",
              "In element '{0}', attribute '{1}' is a Wild ID. But there is already a Wild ID"
                  + " '{2}'. There can be only one.",
              N,
              N,
              N),
          t(
              "cvc-complex-type.5.2",
              "In element '{0}', attribute '{1}' is a Wild ID. But there is already an attribute"
                  + " '{2}' derived from ID among the {attribute uses}.",
              N,
              N,
              N),
          t("cvc-datatype-valid.1.2.1", "'{0}' is not a valid value for '{1}'.", D, N),
          t("cvc-datatype-valid.1.2.2", "'{0}' is not a valid value of list type '{1}'.", D, N),
          t("cvc-datatype-valid.1.2.3", "'{0}' is not a valid value of union type '{1}'.", D, N),
          t("cvc-elt.1.a", "Cannot find the declaration of element '{0}'.", N),
          t(
              "cvc-elt.1.b",
              "The name of the element does not match the name of the element declaration. Saw"
                  + " '{0}'. Expected '{1}'.",
              N,
              N),
          t(
              "cvc-elt.2",
              "The value of {abstract} in the element declaration for '{0}' must be false.",
              N),
          t(
              "cvc-elt.3.1",
              "Attribute '{1}' must not appear on element '{0}', because the {nillable} property"
                  + " of '{0}' is false.",
              N,
              N),
          t(
              "cvc-elt.3.2.1",
              "Element '{0}' cannot have character or element information [children], because"
                  + " '{1}' is specified.",
              N,
              N),
          t(
              "cvc-elt.3.2.2",
              "There must be no fixed {value constraint} for element '{0}', because '{1}' is"
                  + " specified.",
              N,
              N),
          t(
              "cvc-elt.4.1",
              "The value '{2}' of attribute '{1}' of element '{0}' is not a valid QName.",
              N,
              N,
              D),
          t("cvc-elt.4.2", "Cannot resolve '{1}' to a type definition for element '{0}'.", N, D),
          t(
              "cvc-elt.4.3",
              "Type '{1}' is not validly derived from the type definition, '{2}', of element"
                  + " '{0}'.",
              N,
              N,
              N),
          t(
              "cvc-elt.5.1.1",
              "{value constraint} '{2}' of element '{0}' is not a valid default value for type"
                  + " '{1}'.",
              N,
              N,
              S),
          t(
              "cvc-elt.5.2.2.1",
              "Element '{0}' must have no element information item [children].",
              N),
          t(
              "cvc-elt.5.2.2.2.1",
              "The value '{1}' of element '{0}' does not match the fixed {value constraint} value"
                  + " '{2}'.",
              N,
              D,
              S),
          t(
              "cvc-elt.5.2.2.2.2",
              "The value '{1}' of element '{0}' does not match the {value constraint} value"
                  + " '{2}'.",
              N,
              D,
              S),
          t(
              "cvc-enumeration-valid",
              "Value '{0}' is not facet-valid with respect to enumeration '{1}'. It must be a value"
                  + " from the enumeration.",
              D,
              S),
          t(
              "cvc-fractionDigits-valid",
              "Value '{0}' has {1} fraction digits, but the number of fraction digits has been"
                  + " limited to {2}.",
              D,
              D,
              N),
          t("cvc-id.1", "There is no ID/IDREF binding for IDREF '{0}'.", D),
          t("cvc-id.2", "There are multiple occurrences of ID value '{0}'.", D),
          t(
              "cvc-id.3",
              "A field of identity constraint '{0}' matched element '{1}', but this element does"
                  + " not have a simple type.",
              N,
              N),
          t(
              "cvc-length-valid",
              "Value '{0}' with length = '{1}' is not facet-valid with respect to length '{2}' for"
                  + " type '{3}'.",
              D,
              D,
              N,
              N),
          t(
              "cvc-maxExclusive-valid",
              "Value '{0}' is not facet-valid with respect to maxExclusive '{1}' for type '{2}'.",
              D,
              S,
              N),
          t(
              "cvc-maxInclusive-valid",
              "Value '{0}' is not facet-valid with respect to maxInclusive '{1}' for type '{2}'.",
              D,
              S,
              N),
          t(
              "cvc-maxLength-valid",
              "Value '{0}' with length = '{1}' is not facet-valid with respect to maxLength '{2}'"
                  + " for type '{3}'.",
              D,
              D,
              N,
              N),
          t(
              "cvc-minExclusive-valid",
              "Value '{0}' is not facet-valid with respect to minExclusive '{1}' for type '{2}'.",
              D,
              S,
              N),
          t(
              "cvc-minInclusive-valid",
              "Value '{0}' is not facet-valid with respect to minInclusive '{1}' for type '{2}'.",
              D,
              S,
              N),
          t(
              "cvc-minLength-valid",
              "Value '{0}' with length = '{1}' is not facet-valid with respect to minLength '{2}'"
                  + " for type '{3}'.",
              D,
              D,
              N,
              N),
          t(
              "cvc-pattern-valid",
              "Value '{0}' is not facet-valid with respect to pattern '{1}' for type '{2}'.",
              D,
              S,
              N),
          t(
              "cvc-totalDigits-valid",
              "Value '{0}' has {1} total digits, but the number of total digits has been limited"
                  + " to {2}.",
              D,
              D,
              N),
          t("cvc-type.1", "The type definition '{0}' was not found.", D),
          t("cvc-type.2", "The type definition cannot be abstract for element {0}.", N),
          t(
              "cvc-type.3.1.1",
              "Element '{0}' is a simple type, so it cannot have attributes, excepting those whose"
                  + " namespace name is identical to 'http://www.w3.org/2001/XMLSchema-instance'"
                  + " and whose [local name] is one of 'type', 'nil', 'schemaLocation' or"
                  + " 'noNamespaceSchemaLocation'. However, the attribute, '{1}' was found.",
              N,
              N),
          t(
              "cvc-type.3.1.2",
              "Element '{0}' is a simple type, so it must have no element information item"
                  + " [children].",
              N),
          t("cvc-type.3.1.3", "The value '{1}' of element '{0}' is not valid.", N, D),
          t(
              "cvc-identity-constraint.4.2.1.a",
              "Element \"{0}\" has no value for the key \"{1}\".",
              N,
              N),
          t(
              "cvc-identity-constraint.4.2.2",
              "Duplicate key value [{0}] declared for identity constraint \"{2}\" of element"
                  + " \"{1}\".",
              D,
              N,
              N),
          t(
              "cvc-identity-constraint.4.1",
              "Duplicate unique value [{0}] declared for identity constraint \"{2}\" of element"
                  + " \"{1}\".",
              D,
              N,
              N),
          t(
              "cvc-identity-constraint.3",
              "Field \"{0}\" of identity constraint \"{1}\" matches more than one value within the"
                  + " scope of its selector; fields must match unique values.",
              N,
              N),
          t(
              "cvc-identity-constraint.4.2.3",
              "Element \"{0}\" has the key \"{1}\" which matches an element which has nillable set"
                  + " to true.",
              N,
              N),
          t(
              "cvc-identity-constraint.4.2.1.b",
              "Not enough values specified for <key name=\"{1}\"> identity constraint specified for"
                  + " element \"{0}\".",
              N,
              N),
          t(
              "cvc-identity-constraint.4.3",
              "Key '{0}' with value '{1}' not found for identity constraint of element '{2}'.",
              N,
              D,
              N),
          t(
              "UndeclaredPrefix",
              "Cannot resolve '{0}' as a QName: the prefix '{1}' is not declared.",
              D,
              D));

  private static final List<Pattern> PATTERNS = TEMPLATES.stream().map(Template::pattern).toList();

  private static final Pattern WHITESPACE = Pattern.compile("[ \\t\\r\\n]+");

  private Masking() {}

  private static Template t(String constraint, String text, Arg... args) {
    return new Template(constraint, text, List.of(args));
  }

  /**
   * A masked message.
   *
   * @param constraint the constraint identifier, or {@value #UNKNOWN}
   * @param message the masked message
   */
  record Masked(String constraint, String message) {}

  /**
   * Masks a validator message.
   *
   * @param message the message as the validator reported it
   * @param values the values of the element the validator was at: its text and its attribute values
   * @return the constraint and the masked message
   */
  static Masked mask(String message, List<String> values) {
    for (int i = 0; i < TEMPLATES.size(); i++) {
      Template template = TEMPLATES.get(i);
      String body = body(message, template.constraint());
      if (body == null) {
        continue;
      }
      Matcher m = PATTERNS.get(i).matcher(body);
      if (m.matches()) {
        return new Masked(template.constraint(), render(template, m, values));
      }
    }
    return new Masked(UNKNOWN, VALUE);
  }

  /** The message without its {@code constraint: } prefix; the prefix is optional. */
  private static String body(String message, String constraint) {
    String prefix = constraint + ": ";
    return message.startsWith(prefix) ? message.substring(prefix.length()) : message;
  }

  private static String render(Template template, Matcher m, List<String> values) {
    List<Integer> order = template.order();
    boolean trustSplit = true;
    if (template.args().contains(Arg.SCHEMA)) {
      for (int g = 0; g < order.size(); g++) {
        if (template.args().get(order.get(g)) == Arg.DATA && !isValueOf(m.group(g + 1), values)) {
          trustSplit = false;
        }
      }
    }
    StringBuilder out = new StringBuilder(template.constraint()).append(": ");
    Matcher p = PLACEHOLDER.matcher(template.text());
    int last = 0;
    int g = 0;
    while (p.find()) {
      out.append(template.text(), last, p.start());
      Arg arg = template.args().get(Integer.parseInt(p.group(1)));
      out.append(arg == Arg.DATA || (arg == Arg.SCHEMA && !trustSplit) ? VALUE : m.group(g + 1));
      last = p.end();
      g++;
    }
    out.append(template.text().substring(last));
    return out.toString();
  }

  /**
   * Whether a masked argument is one of the element's values (as is, whitespace-collapsed, or one
   * whitespace-separated token of it), which proves the message was split where the template says.
   */
  static boolean isValueOf(String argument, List<String> values) {
    for (String v : values) {
      if (v.equals(argument)) {
        return true;
      }
      String collapsed = WHITESPACE.matcher(v).replaceAll(" ").strip();
      if (collapsed.equals(argument)) {
        return true;
      }
      if (!argument.isEmpty() && !WHITESPACE.matcher(argument).find()) {
        for (String token : WHITESPACE.split(collapsed, -1)) {
          if (token.equals(argument)) {
            return true;
          }
        }
      }
    }
    return false;
  }
}
