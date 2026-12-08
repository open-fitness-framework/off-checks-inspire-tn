package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Numbers for values that repeat a lot (names, code spaces, nil reasons); -1 stands for none. */
final class Interner<T> {

  private final List<T> values = new ArrayList<>();
  private final Map<T, Integer> numbers = new HashMap<>();

  int number(@Nullable T value) {
    if (value == null) {
      return -1;
    }
    Integer n = numbers.get(value);
    if (n == null) {
      n = values.size();
      values.add(value);
      numbers.put(value, n);
    }
    return n;
  }

  /** The number of a value, or -1 if it has none. */
  int find(T value) {
    Integer n = numbers.get(value);
    return n == null ? -1 : n;
  }

  @Nullable T value(int number) {
    return number < 0 ? null : values.get(number);
  }
}
