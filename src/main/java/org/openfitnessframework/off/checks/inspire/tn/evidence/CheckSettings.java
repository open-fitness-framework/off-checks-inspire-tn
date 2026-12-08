package org.openfitnessframework.off.checks.inspire.tn.evidence;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * The check configuration of the evidence rule: {@code maxErrorGroups} and {@code
 * maxOccurrencesPerGroup}, integers from 1 to 10,000, default 100 each. They change only the
 * evidence, never the outcome.
 *
 * @param maxErrorGroups the most groups listed
 * @param maxOccurrencesPerGroup the most occurrences listed per group
 */
public record CheckSettings(int maxErrorGroups, int maxOccurrencesPerGroup) {

  /** The name of the group cap. */
  public static final String MAX_ERROR_GROUPS = "maxErrorGroups";

  /** The name of the occurrence cap. */
  public static final String MAX_OCCURRENCES_PER_GROUP = "maxOccurrencesPerGroup";

  /** The default of both caps. */
  public static final int DEFAULT = 100;

  /** The smallest allowed cap. */
  public static final int MIN = 1;

  /** The largest allowed cap. */
  public static final int MAX = 10_000;

  /** The defaults. */
  public static final CheckSettings DEFAULTS = new CheckSettings(DEFAULT, DEFAULT);

  /**
   * The settings, or the first member that is not allowed.
   *
   * @param settings the settings, or {@code null} if invalid
   * @param invalidMember the name of the first member (in code-point order) that is unknown or has
   *     an invalid value, or {@code null}
   */
  public record Read(@Nullable CheckSettings settings, @Nullable String invalidMember) {}

  /**
   * Reads a check configuration.
   *
   * @param configuration the configuration, or {@code null} if there is none
   * @return the settings or the invalid member
   */
  public static Read read(@Nullable JsonObject configuration) {
    if (configuration == null) {
      return new Read(DEFAULTS, null);
    }
    Map<String, JsonValue> members = configuration.members();
    List<String> names = new ArrayList<>(new TreeSet<>(members.keySet()));
    int groups = DEFAULT;
    int occurrences = DEFAULT;
    for (String name : names) {
      JsonValue value = members.get(name);
      Integer cap = value == null ? null : cap(value);
      if (name.equals(MAX_ERROR_GROUPS) && cap != null) {
        groups = cap;
      } else if (name.equals(MAX_OCCURRENCES_PER_GROUP) && cap != null) {
        occurrences = cap;
      } else {
        return new Read(null, name);
      }
    }
    return new Read(new CheckSettings(groups, occurrences), null);
  }

  private static @Nullable Integer cap(JsonValue value) {
    if (!(value instanceof JsonNumber number) || !number.isPlainInteger()) {
      return null;
    }
    BigDecimal d = number.bigDecimalValue();
    if (d.compareTo(BigDecimal.valueOf(MIN)) < 0 || d.compareTo(BigDecimal.valueOf(MAX)) > 0) {
      return null;
    }
    return d.intValueExact();
  }
}
