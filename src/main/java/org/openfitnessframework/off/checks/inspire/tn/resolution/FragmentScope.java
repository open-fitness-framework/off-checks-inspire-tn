package org.openfitnessframework.off.checks.inspire.tn.resolution;

import org.jspecify.annotations.Nullable;

/** Where a reference {@code #id} looks for its target (parameter {@code fragmentScope}). */
public enum FragmentScope {
  /** Only the referencing file (the XML rule); the default. */
  FILE("file"),
  /** The referencing file first, then every file of the snapshot. */
  SNAPSHOT("snapshot");

  private final String json;

  FragmentScope(String json) {
    this.json = json;
  }

  /**
   * The value in the parameters and the evidence.
   *
   * @return {@code file} or {@code snapshot}
   */
  public String json() {
    return json;
  }

  /**
   * The scope of a parameter value.
   *
   * @param value the value
   * @return the scope, or {@code null} if the value names none
   */
  public static @Nullable FragmentScope of(String value) {
    for (FragmentScope s : values()) {
      if (s.json.equals(value)) {
        return s;
      }
    }
    return null;
  }
}
