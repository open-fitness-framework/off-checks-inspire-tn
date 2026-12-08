package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.evidence.PlainUris;

/**
 * The English group messages. A value from the data stays only where the spec allows it: an
 * offending code or a {@code nilReason} that is a plain absolute URI (AC-17), and the five standard
 * {@code nilReason}s (AC-18); anything else is {@code {value}}. The codelist id, the extensibility
 * and item ids come from the pinned snapshot and stay.
 */
final class Messages {

  /** The placeholder of a masked value. */
  static final String VALUE = "{value}";

  private static final List<String> NIL_REASONS =
      List.of("inapplicable", "missing", "template", "unknown", "withheld");

  private Messages() {}

  /** A code that is in no item of a codelist (or in one whose status counts as not in it). */
  static String notInCodelist(String code, Codelist codelist) {
    return "'" + code(code) + "' is not in codelist '" + codelist.id() + "'";
  }

  /** A code of a retired item; the code is an item id of the snapshot. */
  static String retired(String code, Codelist codelist) {
    return "'" + code + "' is retired in codelist '" + codelist.id() + "'";
  }

  /** A code of a superseded item; the code is an item id of the snapshot. */
  static String superseded(String code, Codelist codelist) {
    return "'" + code + "' is superseded in codelist '" + codelist.id() + "'";
  }

  /** A code outside an extensible codelist. */
  static String extension(String code, Codelist codelist) {
    return "'"
        + code(code)
        + "' is not in codelist '"
        + codelist.id()
        + "', whose extensibility is '"
        + codelist.extensibility()
        + "'";
  }

  /** A void value. */
  static String voidValue(@Nullable String nilReason) {
    if (nilReason == null) {
      return "The value is void without nilReason";
    }
    return "The value is void with nilReason '" + nilReason(nilReason) + "'";
  }

  /** A bound property without href that is not void. */
  static String notAReference() {
    return "The property has no xlink:href and is not void";
  }

  /** The code as it may appear in a message. */
  static String code(String code) {
    return isPlainAbsoluteUri(code) ? code : VALUE;
  }

  /** The nilReason as it may appear in a message. */
  static String nilReason(String nilReason) {
    if (NIL_REASONS.contains(nilReason) || isPlainAbsoluteUri(nilReason)) {
      return nilReason;
    }
    return VALUE;
  }

  /**
   * Whether a value is a plain absolute URI ({@link PlainUris#isPlainAbsoluteUri}).
   *
   * @param value the value
   * @return {@code true} if it may stay unmasked
   */
  static boolean isPlainAbsoluteUri(String value) {
    return PlainUris.isPlainAbsoluteUri(value);
  }
}
