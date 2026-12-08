package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.openfitnessframework.off.checks.inspire.tn.reference.XmlReferenceResolutionCheck;
import org.openfitnessframework.off.checks.inspire.tn.topology.LinkNodeGeometryCheck;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionDefinition;
import org.openfitnessframework.off.engine.spi.Check;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;

/**
 * The child JVM of {@link ResolutionBudgetTest} (PROJ-14 AC-4), also used by hand for the
 * design-target runs of AC-1 and AC-2: runs one check alone on every {@code .gml} file of a
 * snapshot directory, with the parameters of a statement, and prints one line with the outcome, the
 * details, the heap and the time. The heap is the child's {@code -Xmx}.
 *
 * <p>Arguments: {@code reference} or {@code topology}; a statements file (PROJ-10's {@code
 * performance-statements.json}, or the worst-case statement); the statement's name; the snapshot
 * directory; the output directory.
 */
public final class ResolutionBudgetRun {

  private ResolutionBudgetRun() {}

  /**
   * Runs the check.
   *
   * @param args see the class comment
   * @throws Exception on any failure (the caller sees a non-zero exit)
   */
  public static void main(String[] args) throws Exception {
    String kind = args[0];
    JsonObject parameters = parameters(Path.of(args[1]), args[2]);
    Path snapshot = Path.of(args[3]);
    Path output = Files.createDirectories(Path.of(args[4]));
    List<String> files = new ArrayList<>();
    try (Stream<Path> list = Files.list(snapshot)) {
      list.map(p -> p.getFileName().toString())
          .filter(n -> n.endsWith(".gml"))
          .sorted()
          .forEach(files::add);
    }
    Check check =
        kind.equals("topology") ? new LinkNodeGeometryCheck() : new XmlReferenceResolutionCheck();
    ArtifactRef ref =
        kind.equals("topology")
            ? LinkNodeGeometryCheck.DEFINITION
            : XmlReferenceResolutionCheck.DEFINITION;
    AssertionDefinition definition;
    try (InputStream in = Objects.requireNonNull(check.openDefinition(ref))) {
      definition = AssertionDefinition.read(in.readAllBytes()).value();
    }
    CheckContext context =
        new CheckContext(
            snapshot,
            files,
            parameters,
            ref,
            definition,
            null,
            output,
            Instant.now().plusSeconds(3600),
            r -> Optional.empty());
    long start = System.nanoTime();
    CheckResult.Test result = (CheckResult.Test) check.execute(context);
    long nanos = System.nanoTime() - start;
    long peak = 0;
    for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
      if (pool.getType() == MemoryType.HEAP) {
        peak += pool.getPeakUsage().getUsed();
      }
    }
    StringBuilder details = new StringBuilder();
    JsonObject d = result.details();
    if (d != null) {
      for (Map.Entry<String, JsonValue> e : d.members().entrySet()) {
        details
            .append(' ')
            .append(e.getKey())
            .append('=')
            .append(
                e.getValue() instanceof JsonNumber n ? n.bigDecimalValue().toPlainString() : "?");
      }
    }
    System.out.println(
        String.format(
            Locale.ROOT,
            "RESOLUTION_BUDGET check=%s statement=%s files=%d outcome=%s limitations=%s%s"
                + " heapPoolPeaksSumMiB=%.1f maxHeapMiB=%.1f seconds=%.2f",
            kind,
            args[2],
            files.size(),
            result.outcome().name(),
            result.limitations(),
            details,
            peak / 1048576.0,
            Runtime.getRuntime().maxMemory() / 1048576.0,
            nanos / 1e9));
  }

  /** The parameters of a named statement in a statements file, or of a single statement file. */
  static JsonObject parameters(Path file, String name) throws IOException {
    Validation<JsonValue> v = OffJson.parse(Files.readAllBytes(file));
    if (!v.isValid() || !(v.value() instanceof JsonObject root)) {
      throw new IllegalArgumentException("not a JSON object: " + file);
    }
    List<JsonValue> statements =
        root.members().get("statements") instanceof JsonArray a ? a.elements() : List.of(root);
    for (JsonValue s : statements) {
      if (s instanceof JsonObject o
          && o.members().get("name") instanceof JsonString n
          && n.value().equals(name)
          && o.members().get("parameters") instanceof JsonObject p) {
        return p;
      }
    }
    throw new IllegalArgumentException("no statement " + name + " in " + file);
  }
}
