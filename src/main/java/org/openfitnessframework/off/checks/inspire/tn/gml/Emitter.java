package org.openfitnessframework.off.checks.inspire.tn.gml;

import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * The collector of the second reading pass: turns what the parser finds in one file into records
 * for a {@link GmlReader.Sink}, in the order of the start tags. A reference on an element that may
 * still turn out to be void waits until that is decided (its void property follows at once, or
 * anything else shows that it is not void).
 */
final class Emitter implements Collector {

  private final GmlSnapshot snapshot;
  private final GmlReader.Sink sink;
  private final int file;
  private final String path;
  private final boolean incomplete;
  private @Nullable Reference pending;
  private @Nullable QName pendingOuter;

  Emitter(GmlSnapshot snapshot, int file, GmlReader.Sink sink) {
    this.snapshot = snapshot;
    this.sink = sink;
    this.file = file;
    this.path = snapshot.files().get(file).path();
    this.incomplete = snapshot.files().get(file).outcome() == FileOutcome.INCOMPLETE;
  }

  @Override
  public void problem(ReadingProblem problem) {
    // the first pass has reported every problem
  }

  @Override
  public void object(
      int object,
      int line,
      int column,
      QName element,
      String gmlId,
      boolean validId,
      boolean member,
      int enclosing,
      @Nullable String enclosingId) {
    flush();
    sink.object(
        new GmlObject(
            object,
            path,
            line,
            column,
            element,
            gmlId,
            validId,
            member,
            enclosing,
            enclosingId,
            incomplete));
  }

  @Override
  public void identifier(
      int object,
      QName element,
      @Nullable String codeSpace,
      String value,
      int rule,
      boolean firstOfObject) {
    flush();
    sink.identifier(new Identifier(object, codeSpace, value, rule));
  }

  @Override
  public void rule(int rule, boolean matched) {
    // counted in the first pass
  }

  @Override
  public void reference(
      int line,
      int column,
      QName element,
      int enclosing,
      @Nullable String enclosingId,
      @Nullable QName outer,
      String value,
      boolean mayBeVoid) {
    flush();
    Reference reference =
        snapshot.reference(file, line, column, element, enclosing, enclosingId, value);
    if (mayBeVoid) {
      pending = reference;
      pendingOuter = outer;
    } else {
      sink.reference(reference, outer, false);
    }
  }

  @Override
  public void voidProperty(
      int line,
      int column,
      QName element,
      int enclosing,
      @Nullable String enclosingId,
      @Nullable QName outer,
      @Nullable String nilReason,
      boolean xsiNil) {
    Reference r = pending;
    if (r != null && r.line() == line && r.column() == column && r.element().equals(element)) {
      pending = null;
      sink.reference(r, pendingOuter, true);
    } else {
      flush();
    }
    sink.voidProperty(
        new VoidProperty(
            path, line, column, element, enclosing, enclosingId, nilReason, xsiNil, incomplete),
        outer);
  }

  /** Hands on a waiting reference as not void. */
  void flush() {
    Reference r = pending;
    if (r != null) {
      pending = null;
      sink.reference(r, pendingOuter, false);
    }
  }
}
