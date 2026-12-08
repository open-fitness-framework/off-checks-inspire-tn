package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The path of an occurrence: the steps from the nearest enclosing element with a valid {@code
 * gml:id} (the anchor) down to the element concerned, or from the root if there is no anchor.
 *
 * <p>Each step keeps the sibling counter of its name in its parent. The counter goes on counting
 * after the occurrence was recorded, so when the path is written the step knows whether its parent
 * has several children of that name and gets a 1-based index {@code [n]} only then.
 *
 * @param rooted {@code true} for a positional path from the root, {@code false} for an anchored one
 * @param steps the steps, the first one is the anchor or the root
 */
public record ElementPath(boolean rooted, List<Step> steps) {

  /** Copies the steps. */
  public ElementPath {
    steps = List.copyOf(steps);
  }

  /**
   * One element of a path.
   *
   * @param prefix the prefix in the document ({@code ""} for none)
   * @param namespace the namespace URI ({@code ""} for none)
   * @param localName the local name
   * @param index the 1-based position among the siblings of the same name, or 0 if unknown
   * @param siblings the counter of siblings of the same name in the parent, or {@code null} if
   *     there is none (the root) or it is not kept
   * @param idPrefix the prefix of the anchor's {@code gml:id} attribute, else {@code null}
   * @param id the anchor's {@code gml:id}, else {@code null}
   */
  public record Step(
      String prefix,
      String namespace,
      String localName,
      int index,
      @Nullable Counter siblings,
      @Nullable String idPrefix,
      @Nullable String id) {

    /**
     * Whether the step is written with its index: only if its parent has several children of its
     * name.
     *
     * @return {@code true} if an index is written
     */
    public boolean indexed() {
      Counter counter = siblings;
      return counter != null && counter.count > 1 && index > 0;
    }
  }

  /** The number of children of one name an element has had so far. */
  public static final class Counter {
    int count;

    /** A counter at zero. */
    public Counter() {}

    /** Counts one more child. */
    public void increment() {
      count++;
    }

    /**
     * The children counted so far.
     *
     * @return the count
     */
    public int count() {
      return count;
    }
  }
}
