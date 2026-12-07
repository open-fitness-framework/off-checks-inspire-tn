package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * A composite identifier rule supplied by a check: a property element (a direct child of an
 * object), the elements inside it whose values are read, and a template that joins them. For
 * example property {@code base:inspireId}, children {@code base:namespace} and {@code
 * base:localId}, template {@code {namespace}/{localId}}.
 *
 * <p>A placeholder {@code {name}} stands for the child whose local name is {@code name}. A child is
 * the first element with its name anywhere inside the property; its value is its own text, trimmed
 * of leading and trailing XML whitespace. A present but empty child gives an empty value. An object
 * whose property lacks a child the template needs gets no identifier from the rule.
 */
public final class IdentifierRule {

  private final QName property;
  private final List<QName> children;
  private final String template;
  private final List<String> literals;
  private final List<Integer> placeholders;
  private final boolean[] needed;

  private IdentifierRule(QName property, List<QName> children, String template) {
    this.property = Objects.requireNonNull(property, "property");
    this.children = List.copyOf(children);
    this.template = Objects.requireNonNull(template, "template");
    for (int i = 0; i < this.children.size(); i++) {
      for (int j = 0; j < i; j++) {
        if (this.children.get(i).getLocalPart().equals(this.children.get(j).getLocalPart())) {
          throw new IllegalArgumentException("two children with the same local name");
        }
      }
    }
    List<String> parts = new ArrayList<>();
    List<Integer> slots = new ArrayList<>();
    StringBuilder literal = new StringBuilder();
    int i = 0;
    while (i < template.length()) {
      char c = template.charAt(i);
      if (c == '}') {
        throw new IllegalArgumentException("unmatched } in template");
      }
      if (c != '{') {
        literal.append(c);
        i++;
        continue;
      }
      int close = template.indexOf('}', i);
      if (close < 0) {
        throw new IllegalArgumentException("unmatched { in template");
      }
      String name = template.substring(i + 1, close);
      int child = childIndex(name);
      if (child < 0) {
        throw new IllegalArgumentException("template placeholder names no child");
      }
      parts.add(literal.toString());
      literal.setLength(0);
      slots.add(child);
      i = close + 1;
    }
    if (slots.isEmpty()) {
      throw new IllegalArgumentException("template has no placeholder");
    }
    parts.add(literal.toString());
    this.literals = List.copyOf(parts);
    this.placeholders = List.copyOf(slots);
    this.needed = new boolean[this.children.size()];
    for (int slot : slots) {
      needed[slot] = true;
    }
  }

  /**
   * A rule.
   *
   * @param property the property element, a direct child of the object
   * @param children the elements inside the property whose values are read; their local names must
   *     differ
   * @param template the template; every {@code {name}} must name a child by its local name, and
   *     there must be at least one
   * @return the rule
   * @throws IllegalArgumentException if the template or the children are not valid
   */
  public static IdentifierRule of(QName property, List<QName> children, String template) {
    return new IdentifierRule(property, children, template);
  }

  private int childIndex(String name) {
    for (int i = 0; i < children.size(); i++) {
      if (children.get(i).getLocalPart().equals(name)) {
        return i;
      }
    }
    return -1;
  }

  /**
   * The property element.
   *
   * @return the name
   */
  public QName property() {
    return property;
  }

  /**
   * The children whose values are read.
   *
   * @return the names
   */
  public List<QName> children() {
    return children;
  }

  /**
   * The template.
   *
   * @return the template as given
   */
  public String template() {
    return template;
  }

  /** Whether the template needs the child with this index. */
  boolean needs(int child) {
    return needed[child];
  }

  /** Joins the values (one per child, by child index) into the identifier. */
  String join(@Nullable String[] values) {
    StringBuilder sb = new StringBuilder(literals.get(0));
    for (int i = 0; i < placeholders.size(); i++) {
      sb.append(Objects.requireNonNull(values[placeholders.get(i)])).append(literals.get(i + 1));
    }
    return sb.toString();
  }

  @Override
  public boolean equals(@Nullable Object other) {
    return other instanceof IdentifierRule r
        && property.equals(r.property)
        && children.equals(r.children)
        && template.equals(r.template);
  }

  @Override
  public int hashCode() {
    return Objects.hash(property, children, template);
  }

  @Override
  public String toString() {
    return "IdentifierRule[" + property + ", " + children + ", " + template + "]";
  }
}
