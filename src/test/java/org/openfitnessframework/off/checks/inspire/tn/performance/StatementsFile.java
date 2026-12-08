package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.Statement;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ArtifactRef;

/**
 * The four statements of the run (PROJ-10 AC-5), recorded next to the workflow in {@code
 * .github/workflows/performance-statements.json}. Every artifact reference in the parameters must
 * name an artifact of the artifact directory with the same digest, so that a stale file fails
 * before anything is measured.
 */
final class StatementsFile {

  /** The file in the repository. */
  static final Path SOURCE = Path.of(".github", "workflows", "performance-statements.json");

  /** The statement names, in order; the expectations use them. */
  static final List<String> NAMES = List.of("schema", "codelist", "reference", "topology");

  /**
   * One statement with its name and title.
   *
   * @param name {@code schema}, {@code codelist}, {@code reference} or {@code topology}
   * @param title the title shown in the summary
   * @param statement the definition and parameters
   */
  record Named(String name, String title, Statement statement) {}

  private final List<Named> statements;

  private StatementsFile(List<Named> statements) {
    this.statements = List.copyOf(statements);
  }

  /**
   * Reads the statements and checks their artifact references against the artifact directory.
   *
   * @param file the statements file
   * @param artifacts the artifact directory with {@code artifacts.json}
   * @return the statements
   * @throws IOException if a file cannot be read
   * @throws IllegalArgumentException if the file is not as expected
   */
  static StatementsFile load(Path file, Path artifacts) throws IOException {
    JsonObject root = JsonTree.read(file);
    Map<String, String> pinned = new HashMap<>();
    for (JsonValue a :
        JsonTree.array(JsonTree.read(artifacts.resolve("artifacts.json")), "/artifacts")) {
      pinned.put(JsonTree.string(a, "/id"), JsonTree.string(a, "/digest/value"));
    }
    List<Named> list = new ArrayList<>();
    for (JsonValue v : JsonTree.array(root, "/statements")) {
      String name = JsonTree.string(v, "/name");
      Validation<ArtifactRef> definition =
          ArtifactRef.read(JsonTree.at(v, "/definition").orElseThrow());
      if (!definition.isValid()) {
        throw new IllegalArgumentException(
            file + ": statement " + name + " has an invalid definition reference");
      }
      JsonObject parameters = JsonTree.object(v, "/parameters");
      List<String> wrong = new ArrayList<>();
      refs(parameters, pinned, wrong);
      if (!wrong.isEmpty()) {
        throw new IllegalArgumentException(
            file
                + ": statement "
                + name
                + " names artifacts that "
                + artifacts
                + " does not pin: "
                + wrong);
      }
      list.add(
          new Named(
              name, JsonTree.string(v, "/title"), new Statement(definition.value(), parameters)));
    }
    if (!list.stream().map(Named::name).toList().equals(NAMES)) {
      throw new IllegalArgumentException(file + ": the statements must be " + NAMES);
    }
    return new StatementsFile(list);
  }

  /** Collects every {@code {id, digest}} object whose digest differs from the pinned one. */
  private static void refs(JsonValue value, Map<String, String> pinned, List<String> wrong) {
    if (value instanceof JsonObject o) {
      if (o.members().containsKey("id") && o.members().containsKey("digest")) {
        String id = JsonTree.string(o, "/id");
        String digest = JsonTree.string(o, "/digest/value");
        if (!digest.equals(pinned.get(id))) {
          wrong.add(id);
        }
        return;
      }
      o.members().values().forEach(v -> refs(v, pinned, wrong));
    } else if (value instanceof JsonArray a) {
      a.elements().forEach(v -> refs(v, pinned, wrong));
    }
  }

  List<Named> statements() {
    return statements;
  }

  static boolean exists(Path file) {
    return Files.isRegularFile(file);
  }
}
