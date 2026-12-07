package org.example.ofe.sample;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.example.textlib.Words;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.EvidenceRole;
import org.openfitnessframework.off.core.model.Outcome;
import org.openfitnessframework.off.core.model.ResultReason;
import org.openfitnessframework.off.engine.spi.CheckContext;
import org.openfitnessframework.off.engine.spi.CheckResult;
import org.openfitnessframework.off.engine.spi.EvidenceFile;

/**
 * The sample check: whether the snapshot contains a word ({@code contains-word}) or every word of
 * a pinned word list ({@code contains-listed-words}). It splits text with the bundled library, so a
 * run through the engine proves that the relocated library is loaded from the plug-in JAR.
 */
public final class SampleCheck extends CatalogCheck {

  static final String CONTAINS_WORD = "https://example.org/defs/sample/contains-word/1.0";
  static final String CONTAINS_LISTED_WORDS =
      "https://example.org/defs/sample/contains-listed-words/1.0";

  /** Creates the check. */
  public SampleCheck() {}

  @Override
  public CheckResult execute(CheckContext context) throws Exception {
    List<String> files =
        context.files().isEmpty()
            ? List.of("")
            : context.files();
    Set<String> words = new HashSet<>();
    int count = 0;
    for (String file : files) {
      Path path = file.isEmpty() ? context.snapshot() : context.snapshot().resolve(file);
      List<String> found = Words.of(Files.readString(path, StandardCharsets.UTF_8));
      count += found.size();
      words.addAll(found);
    }
    Map<String, JsonValue> counts = new LinkedHashMap<>();
    counts.put("files", number(files.size()));
    counts.put("words", number(count));
    List<String> wanted;
    if (is(context.definitionRef(), CONTAINS_WORD)) {
      JsonString word = (JsonString) context.parameters().members().get("word");
      wanted = Words.of(word.value());
    } else {
      ArtifactRef list =
          ArtifactRef.read(context.parameters().members().get("wordList")).value();
      Optional<byte[]> bytes = context.artifact(list);
      if (bytes.isEmpty()) {
        return CheckResult.cantTell(ResultReason.EXECUTION_ERROR)
            .withLimitations(List.of("the word list is not available"));
      }
      wanted = Words.of(new String(bytes.get(), StandardCharsets.UTF_8));
      counts.put("listedWords", number(wanted.size()));
    }
    List<String> missing = new ArrayList<>();
    for (String word : wanted) {
      if (!words.contains(word)) {
        missing.add(word);
      }
    }
    counts.put("missing", number(missing.size()));
    JsonObject details = new JsonObject(counts);
    Files.writeString(
        context.outputDirectory().resolve("counts.json"),
        "{\"files\":" + files.size() + ",\"words\":" + count + ",\"missing\":" + missing.size() + "}",
        StandardCharsets.UTF_8);
    return CheckResult.test(missing.isEmpty() && !wanted.isEmpty() ? Outcome.PASSED : Outcome.FAILED)
        .withDetails(details)
        .withEvidence(
            List.of(
                new EvidenceFile(
                    "counts.json", "application/json", EvidenceRole.LOG, "Counts of the sample")));
  }

  private static JsonNumber number(int value) {
    return new JsonNumber(Integer.toString(value));
  }
}
