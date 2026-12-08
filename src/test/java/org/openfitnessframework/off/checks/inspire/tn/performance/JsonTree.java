package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonBoolean;
import org.openfitnessframework.off.core.json.JsonLimits;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

/** Reading helpers over off-core's strict JSON for the performance run's files. */
final class JsonTree {

  private static final JsonLimits LIMITS =
      JsonLimits.DEFAULTS
          .withMaxDocumentBytes(64 * 1024 * 1024)
          .withMaxObjectMembers(100_000)
          .withMaxArrayElements(100_000);

  private JsonTree() {}

  static JsonObject parse(byte[] bytes, String what) {
    Validation<JsonValue> parsed = OffJson.parse(bytes, LIMITS);
    if (!parsed.isValid() || !(parsed.value() instanceof JsonObject o)) {
      throw new IllegalArgumentException(what + " is not a JSON object: " + parsed.violations());
    }
    return o;
  }

  static JsonObject read(Path file) throws IOException {
    return parse(Files.readAllBytes(file), String.valueOf(file));
  }

  /**
   * The value at a JSON pointer ({@code /counts/errors}, {@code /bindings/0/counts/void}).
   *
   * @param root the root
   * @param pointer the pointer
   * @return the value, if present
   */
  static Optional<JsonValue> at(JsonValue root, String pointer) {
    JsonValue current = root;
    if (pointer.isEmpty()) {
      return Optional.of(root);
    }
    for (String raw : pointer.substring(1).split("/", -1)) {
      String token = raw.replace("~1", "/").replace("~0", "~");
      if (current instanceof JsonObject o) {
        JsonValue next = o.members().get(token);
        if (next == null) {
          return Optional.empty();
        }
        current = next;
      } else if (current instanceof JsonArray a) {
        int index;
        try {
          index = Integer.parseInt(token);
        } catch (NumberFormatException e) {
          return Optional.empty();
        }
        if (index < 0 || index >= a.elements().size()) {
          return Optional.empty();
        }
        current = a.elements().get(index);
      } else {
        return Optional.empty();
      }
    }
    return Optional.of(current);
  }

  static JsonObject object(JsonValue root, String pointer) {
    if (at(root, pointer).orElse(null) instanceof JsonObject o) {
      return o;
    }
    throw new IllegalArgumentException("no object at " + pointer);
  }

  static List<JsonValue> array(JsonValue root, String pointer) {
    if (at(root, pointer).orElse(null) instanceof JsonArray a) {
      return a.elements();
    }
    return List.of();
  }

  static String string(JsonValue root, String pointer) {
    if (at(root, pointer).orElse(null) instanceof JsonString s) {
      return s.value();
    }
    throw new IllegalArgumentException("no string at " + pointer);
  }

  static Optional<String> optionalString(JsonValue root, String pointer) {
    return at(root, pointer).orElse(null) instanceof JsonString s
        ? Optional.of(s.value())
        : Optional.empty();
  }

  static long number(JsonValue root, String pointer) {
    return optionalNumber(root, pointer)
        .orElseThrow(() -> new IllegalArgumentException("no number at " + pointer));
  }

  static Optional<Long> optionalNumber(JsonValue root, String pointer) {
    return at(root, pointer).orElse(null) instanceof JsonNumber n
        ? Optional.of(n.bigDecimalValue().longValueExact())
        : Optional.empty();
  }

  static Optional<BigDecimal> decimal(JsonValue root, String pointer) {
    return at(root, pointer).orElse(null) instanceof JsonNumber n
        ? Optional.of(n.bigDecimalValue())
        : Optional.empty();
  }

  static boolean bool(JsonValue root, String pointer) {
    return at(root, pointer).orElse(null) instanceof JsonBoolean b && b.value();
  }

  /** Converts a parsed tree back into maps, lists, strings, numbers and booleans for writing. */
  static Object plain(JsonValue value) {
    if (value instanceof JsonObject o) {
      Map<String, Object> map = new java.util.LinkedHashMap<>();
      o.members().forEach((k, v) -> map.put(k, plain(v)));
      return map;
    }
    if (value instanceof JsonArray a) {
      List<Object> list = new ArrayList<>();
      a.elements().forEach(v -> list.add(plain(v)));
      return list;
    }
    if (value instanceof JsonString s) {
      return s.value();
    }
    if (value instanceof JsonNumber n) {
      return n.bigDecimalValue();
    }
    if (value instanceof JsonBoolean b) {
      return b.value();
    }
    return "null";
  }
}
