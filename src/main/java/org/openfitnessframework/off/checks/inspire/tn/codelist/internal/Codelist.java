package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

/**
 * A codelist snapshot read from a Re3gistry JSON export: {@code codelist.id}, the extensibility and
 * for each item of {@code codelist.containeditems} its {@code value.id} and {@code value.status}.
 * Statuses and extensibility are the last path segment of their {@code id} (or {@code uri}), so any
 * Re3gistry instance works. Other members are ignored. If an item id repeats, the first item
 * counts.
 *
 * @param id the codelist's id
 * @param extensibility the extensibility: {@code none}, {@code open}, {@code any} or {@code
 *     narrower}
 * @param statuses each item's id and status
 */
record Codelist(String id, String extensibility, Map<String, String> statuses) {

  /** The status of a valid item. */
  static final String VALID = "valid";

  /** The status of a retired item. */
  static final String RETIRED = "retired";

  /** The status of a superseded item. */
  static final String SUPERSEDED = "superseded";

  private static final List<String> EXTENSIBILITIES = List.of("none", "open", "any", "narrower");

  /** Checks and copies the components. */
  Codelist {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(extensibility, "extensibility");
    statuses = Map.copyOf(statuses);
  }

  /**
   * Whether codes outside the list are extensions ({@code open}, {@code any}, {@code narrower}).
   *
   * @return {@code true} if extensible
   */
  boolean extensible() {
    return !extensibility.equals("none");
  }

  /**
   * The status of the item with this id.
   *
   * @param code the code
   * @return the status, or {@code null} if no item has this id
   */
  @Nullable String status(String code) {
    return statuses.get(code);
  }

  /**
   * The result of reading a snapshot.
   *
   * @param codelist the codelist, or {@code null} if the snapshot is invalid
   * @param detail what is wrong, or {@code null}
   */
  record Read(@Nullable Codelist codelist, @Nullable String detail) {}

  /**
   * Reads a snapshot.
   *
   * @param bytes the artifact's bytes
   * @return the codelist, or what is wrong with it
   */
  static Read read(byte[] bytes) {
    Validation<JsonValue> parsed;
    try {
      parsed = OffJson.parse(bytes);
    } catch (RuntimeException e) {
      return invalid("NOT_JSON");
    }
    if (!parsed.isValid()) {
      return invalid("NOT_JSON");
    }
    if (!(parsed.value() instanceof JsonObject root)
        || !(root.members().get("codelist") instanceof JsonObject codelist)) {
      return invalid("CODELIST_MISSING");
    }
    if (!(codelist.members().get("id") instanceof JsonString id)) {
      return invalid("CODELIST_ID_MISSING");
    }
    String extensibility = lastSegment(codelist.members().get("extensibility"));
    if (extensibility == null || !EXTENSIBILITIES.contains(extensibility)) {
      return invalid("EXTENSIBILITY_MISSING");
    }
    if (!(codelist.members().get("containeditems") instanceof JsonArray items)) {
      return invalid("CONTAINEDITEMS_MISSING");
    }
    Map<String, String> statuses = new HashMap<>();
    for (JsonValue item : items.elements()) {
      if (!(item instanceof JsonObject o)
          || !(o.members().get("value") instanceof JsonObject value)
          || !(value.members().get("id") instanceof JsonString itemId)) {
        return invalid("ITEM_ID_MISSING");
      }
      String status = lastSegment(value.members().get("status"));
      if (status == null) {
        return invalid("ITEM_STATUS_MISSING");
      }
      statuses.putIfAbsent(itemId.value(), status);
    }
    return new Read(new Codelist(id.value(), extensibility, statuses), null);
  }

  private static Read invalid(String detail) {
    return new Read(null, detail);
  }

  /** The last path segment of the {@code id}, else the {@code uri}, of an object. */
  private static @Nullable String lastSegment(@Nullable JsonValue value) {
    if (!(value instanceof JsonObject o)) {
      return null;
    }
    JsonValue ref = o.members().get("id");
    if (!(ref instanceof JsonString)) {
      ref = o.members().get("uri");
    }
    if (!(ref instanceof JsonString s)) {
      return null;
    }
    String text = s.value();
    while (text.endsWith("/")) {
      text = text.substring(0, text.length() - 1);
    }
    String segment = text.substring(text.lastIndexOf('/') + 1);
    return segment.isEmpty() ? null : segment;
  }
}
