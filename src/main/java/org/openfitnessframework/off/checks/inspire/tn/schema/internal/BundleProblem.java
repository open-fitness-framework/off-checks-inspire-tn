package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Why the schema bundle cannot be used. It names what is concerned (a ZIP entry, a URL, a
 * namespace, or the constraint and position of a compile error), never a part of a schema.
 *
 * @param code {@code SCHEMA_BUNDLE_UNAVAILABLE} or {@code SCHEMA_BUNDLE_INVALID}
 * @param detail what exactly is wrong
 * @param entry the ZIP entry concerned, or {@code null}
 * @param url the schema URL concerned, or {@code null}
 * @param namespace the namespace concerned, or {@code null}
 * @param constraint the XML Schema constraint identifier of a compile error, or {@code null}
 * @param line the line of a compile error in the schema at {@code url}, or 0
 * @param column the column of a compile error, or 0
 */
record BundleProblem(
    Code code,
    Detail detail,
    @Nullable String entry,
    @Nullable String url,
    @Nullable String namespace,
    @Nullable String constraint,
    int line,
    int column) {

  /** The result codes of a bundle problem. */
  enum Code {
    /** {@code context.artifact} returned nothing. */
    SCHEMA_BUNDLE_UNAVAILABLE,
    /** The bundle is there but cannot be used. */
    SCHEMA_BUNDLE_INVALID
  }

  /** What exactly is wrong. */
  enum Detail {
    /** The artifact is not available. */
    ARTIFACT_NOT_AVAILABLE,
    /** The bytes are not a ZIP archive, or a corrupt one. */
    NOT_A_ZIP,
    /** An entry name is empty, absolute, contains {@code ..} or a backslash. */
    ENTRY_NAME_NOT_ALLOWED,
    /** An entry name appears twice. */
    DUPLICATE_ENTRY,
    /** More than 10,000 entries. */
    TOO_MANY_ENTRIES,
    /** The entries uncompress to more than 256 MiB. */
    TOO_LARGE,
    /** An entry schema, import or include is not in the bundle. */
    SCHEMA_MISSING,
    /** An import without location names a namespace no schema of the set declares. */
    NAMESPACE_NOT_DECLARED,
    /** The schema set does not compile as XML Schema 1.0 within the validator's limits. */
    SCHEMA_SET_DOES_NOT_COMPILE
  }

  /** Checks the components. */
  BundleProblem {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(detail, "detail");
  }

  static BundleProblem unavailable() {
    return new BundleProblem(
        Code.SCHEMA_BUNDLE_UNAVAILABLE,
        Detail.ARTIFACT_NOT_AVAILABLE,
        null,
        null,
        null,
        null,
        0,
        0);
  }

  static BundleProblem zip(Detail detail, @Nullable String entry) {
    return new BundleProblem(Code.SCHEMA_BUNDLE_INVALID, detail, entry, null, null, null, 0, 0);
  }

  static BundleProblem missing(String url) {
    return new BundleProblem(
        Code.SCHEMA_BUNDLE_INVALID, Detail.SCHEMA_MISSING, null, url, null, null, 0, 0);
  }

  static BundleProblem undeclared(String namespace) {
    return new BundleProblem(
        Code.SCHEMA_BUNDLE_INVALID,
        Detail.NAMESPACE_NOT_DECLARED,
        null,
        null,
        namespace,
        null,
        0,
        0);
  }

  static BundleProblem compile(
      @Nullable String url, @Nullable String constraint, int line, int column) {
    return new BundleProblem(
        Code.SCHEMA_BUNDLE_INVALID,
        Detail.SCHEMA_SET_DOES_NOT_COMPILE,
        null,
        url,
        null,
        constraint,
        Math.max(0, line),
        Math.max(0, column));
  }
}
