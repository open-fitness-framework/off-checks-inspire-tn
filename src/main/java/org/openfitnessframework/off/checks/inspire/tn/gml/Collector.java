package org.openfitnessframework.off.checks.inspire.tn.gml;

import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * What {@link FileParser} finds in one file, in document order: the lean index of the first reading
 * pass ({@link GmlSnapshot}) and the records of the second ({@link Emitter}) receive the same
 * calls, so both passes follow PROJ-4's rules alike.
 */
interface Collector {

  /**
   * A reading problem.
   *
   * @param problem the problem
   */
  void problem(ReadingProblem problem);

  /**
   * An object (an element with a GML 3.2 {@code gml:id}) starts.
   *
   * @param object its number in the snapshot
   * @param line the line of its start tag
   * @param column the column of its start tag
   * @param element its name
   * @param gmlId its {@code gml:id} as written
   * @param validId whether the id is a valid NCName
   * @param member whether it is a member (depth 1 or 3)
   * @param enclosing the nearest enclosing object, or -1
   * @param enclosingId the {@code gml:id} of that object, or {@code null}
   */
  void object(
      int object,
      int line,
      int column,
      QName element,
      String gmlId,
      boolean validId,
      boolean member,
      int enclosing,
      @Nullable String enclosingId);

  /**
   * An identifier of an object.
   *
   * @param object the object's number
   * @param element the object's element name
   * @param codeSpace the code space of a {@code gml:identifier}, or {@code null}
   * @param value the trimmed value
   * @param rule the composite rule, or -1 for {@code gml:identifier}
   * @param firstOfObject whether it is the object's first identifier
   */
  void identifier(
      int object,
      QName element,
      @Nullable String codeSpace,
      String value,
      int rule,
      boolean firstOfObject);

  /**
   * A composite rule applied to one property element.
   *
   * @param rule the rule
   * @param matched whether it gave an identifier
   */
  void rule(int rule, boolean matched);

  /**
   * A reference: an {@code xlink:href} at the start of its element.
   *
   * @param line the line of the element's start tag
   * @param column its column
   * @param element the element's name
   * @param enclosing the nearest object among the element and its ancestors, or -1
   * @param enclosingId that object's {@code gml:id}, or {@code null}
   * @param outer the name of the nearest enclosing object without the element itself, or {@code
   *     null}
   * @param value the value as written
   * @param mayBeVoid whether the element can still turn out to be void (it has a {@code nilReason}
   *     or {@code xsi:nil}); its {@link #voidProperty} then follows before any other element's call
   */
  void reference(
      int line,
      int column,
      QName element,
      int enclosing,
      @Nullable String enclosingId,
      @Nullable QName outer,
      String value,
      boolean mayBeVoid);

  /**
   * A void property.
   *
   * @param line the line of the element's start tag
   * @param column its column
   * @param element the element's name
   * @param enclosing the nearest object among the element and its ancestors, or -1
   * @param enclosingId that object's {@code gml:id}, or {@code null}
   * @param outer the name of the nearest enclosing object without the element itself, or {@code
   *     null}
   * @param nilReason the {@code nilReason}, or {@code null}
   * @param xsiNil whether it is void by {@code xsi:nil}
   */
  void voidProperty(
      int line,
      int column,
      QName element,
      int enclosing,
      @Nullable String enclosingId,
      @Nullable QName outer,
      @Nullable String nilReason,
      boolean xsiNil);
}
