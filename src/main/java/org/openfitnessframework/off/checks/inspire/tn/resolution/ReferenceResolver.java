package org.openfitnessframework.off.checks.inspire.tn.resolution;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.FileOutcome;
import org.openfitnessframework.off.checks.inspire.tn.gml.FileResult;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlObject;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlSnapshot;
import org.openfitnessframework.off.checks.inspire.tn.gml.Reference;

/**
 * Resolves references against the object index of one reading pass (PROJ-7 AC-6 to AC-13). The
 * single implementation of the resolution rules: every check that resolves references uses it with
 * the statement's {@link ResolutionParameters}.
 *
 * <ul>
 *   <li>{@code #id}: objects with that {@code gml:id} in the referencing file; with {@link
 *       FragmentScope#SNAPSHOT} and none there, in every file.
 *   <li>{@code path#id}: unresolved with {@link ResolutionCode#TARGET_FILE_NOT_IN_SNAPSHOT} if the
 *       file is not listed, else objects with that {@code gml:id} in that file. {@code path}:
 *       {@link ResolutionCode#NO_FRAGMENT}. A relative reference leaving the snapshot: external.
 *   <li>Absolute: external unless it starts with an internal prefix; internal ones look up the
 *       whole value among the identifiers, then, with a fragment, the fragment as a {@code gml:id}
 *       in every file.
 *   <li>No object: {@link ResolutionCode#TARGET_NOT_FOUND}, or {@link
 *       ResolutionCode#TARGET_NOT_ASSESSABLE} if the target could lie in a file that was not read
 *       completely; several: {@link ResolutionCode#AMBIGUOUS_TARGET}; one of a type not allowed:
 *       {@link ResolutionCode#WRONG_TARGET_TYPE}.
 * </ul>
 *
 * <p>Values are compared exactly; fragments as written. Instances are immutable after construction
 * and may be used by one thread.
 */
public final class ReferenceResolver {

  private final GmlSnapshot snapshot;
  private final ResolutionParameters parameters;
  private final Map<String, FileOutcome> outcomes = new HashMap<>();
  private final boolean allComplete;

  /**
   * A resolver.
   *
   * @param snapshot the result of reading the snapshot with {@link ResolutionParameters#reader()}
   * @param parameters the resolution parameters
   */
  public ReferenceResolver(GmlSnapshot snapshot, ResolutionParameters parameters) {
    this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    this.parameters = Objects.requireNonNull(parameters, "parameters");
    boolean complete = true;
    for (FileResult f : snapshot.files()) {
      outcomes.put(f.path(), f.outcome());
      complete &= isComplete(f.outcome());
    }
    this.allComplete = complete;
  }

  private static boolean isComplete(@Nullable FileOutcome outcome) {
    return outcome == FileOutcome.READ || outcome == FileOutcome.NOT_GML_32;
  }

  /**
   * Whether every file was read completely (none {@code NOT_READ} or {@code INCOMPLETE}).
   *
   * @return {@code true} if every file was read completely
   */
  public boolean allFilesReadCompletely() {
    return allComplete;
  }

  /**
   * The parameters.
   *
   * @return the parameters
   */
  public ResolutionParameters parameters() {
    return parameters;
  }

  /**
   * Resolves one reference.
   *
   * @param reference a reference of the snapshot
   * @param targetTypes the element names a target may have, or {@code null} for any
   * @return the resolution
   */
  public Resolution resolve(Reference reference, @Nullable Collection<QName> targetTypes) {
    return switch (reference.form()) {
      case INVALID -> Resolution.INVALID;
      case OUTSIDE_SNAPSHOT -> Resolution.EXTERNAL;
      case FILE -> Resolution.unresolved(ResolutionCode.NO_FRAGMENT, -1);
      case FILE_FRAGMENT -> {
        String path = Objects.requireNonNull(reference.resolvedPath());
        if (!reference.listed()) {
          yield Resolution.unresolved(ResolutionCode.TARGET_FILE_NOT_IN_SNAPSHOT, -1);
        }
        List<GmlObject> found =
            snapshot.objectsById(path, Objects.requireNonNull(reference.fragment()));
        yield judge(found, isComplete(outcomes.get(path)), targetTypes);
      }
      case LOCAL_FRAGMENT -> {
        String id = Objects.requireNonNull(reference.fragment());
        List<GmlObject> found = snapshot.objectsById(reference.file(), id);
        boolean definite;
        if (parameters.fragmentScope() == FragmentScope.FILE) {
          definite = !reference.fromIncompleteFile();
        } else {
          if (found.isEmpty()) {
            found = snapshot.objectsById(id);
          }
          definite = allComplete;
        }
        yield judge(found, definite, targetTypes);
      }
      case ABSOLUTE, ABSOLUTE_FRAGMENT -> {
        String value = trim(reference.value());
        if (!parameters.isInternal(value)) {
          yield Resolution.EXTERNAL;
        }
        List<GmlObject> found = snapshot.objectsByIdentifier(value);
        String fragment = reference.fragment();
        if (found.isEmpty() && fragment != null) {
          found = snapshot.objectsById(fragment);
        }
        yield judge(found, allComplete, targetTypes);
      }
    };
  }

  private static Resolution judge(
      List<GmlObject> found, boolean definite, @Nullable Collection<QName> targetTypes) {
    if (found.isEmpty()) {
      return definite
          ? Resolution.unresolved(ResolutionCode.TARGET_NOT_FOUND, -1)
          : Resolution.NOT_ASSESSABLE;
    }
    if (found.size() > 1) {
      return Resolution.unresolved(ResolutionCode.AMBIGUOUS_TARGET, -1);
    }
    GmlObject target = found.get(0);
    if (targetTypes != null && !targetTypes.contains(target.element())) {
      return Resolution.unresolved(ResolutionCode.WRONG_TARGET_TYPE, target.index());
    }
    return Resolution.resolved(target.index());
  }

  /** Removes leading and trailing XML whitespace, as PROJ-4 does before classifying. */
  static String trim(String value) {
    int start = 0;
    int end = value.length();
    while (start < end && isXmlWhitespace(value.charAt(start))) {
      start++;
    }
    while (end > start && isXmlWhitespace(value.charAt(end - 1))) {
      end--;
    }
    return value.substring(start, end);
  }

  private static boolean isXmlWhitespace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r';
  }
}
