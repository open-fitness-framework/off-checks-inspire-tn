package org.openfitnessframework.off.checks.inspire.tn.readme;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * PROJ-11: the README as the template guide. Its sections (AC-1), its relative links and anchors
 * and the names of the walk-through (AC-17), and the parts that must agree with other files of the
 * repository (AC-3, AC-8, AC-10, AC-12, AC-19). External links are never fetched.
 */
class ReadmeTest {

  private static final Readme README = Readme.read(Readme.README);

  private static final List<String> SECTIONS =
      List.of(
          "1. What the plug-in checks and what it does not say",
          "2. Using the checks in a profile",
          "3. Layout of the repository",
          "4. Build",
          "5. Manifest and digests",
          "6. Tests",
          "7. Installing in an OFE",
          "8. Trust",
          "9. Measured limits",
          "10. Replacing the checks with your own",
          "11. Third-party files and their terms");

  private static final Pattern DIGEST = Pattern.compile("\\b[0-9a-f]{64}\\b");

  @Test
  void hasTheElevenSectionsInOrderAndNoStatusLine() {
    assertThat(README.sections()).extracting(Readme.Section::title).isEqualTo(SECTIONS);
    String text = String.join("\n", README.lines());
    assertThat(text)
        .doesNotContainIgnoringCase("project initialized")
        .doesNotContain("**Status:**");
  }

  @Test
  void everyRelativeLinkAndAnchorLeadsToAFileOrHeading() {
    List<String> broken = new ArrayList<>();
    List<String> links = README.links();
    assertThat(links).isNotEmpty();
    for (String link : links) {
      if (link.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) {
        continue; // external (https:, mailto:): never fetched
      }
      String problem = problem(Path.of(""), link);
      if (problem != null) {
        broken.add(link + ": " + problem);
      }
    }
    assertThat(broken).as("broken links in README.md").isEmpty();
  }

  /** What is wrong with a relative link, or {@code null}. */
  private static @Nullable String problem(Path base, String link) {
    int hash = link.indexOf('#');
    String path = hash < 0 ? link : link.substring(0, hash);
    String anchor = hash < 0 ? null : link.substring(hash + 1);
    Path target = path.isEmpty() ? Readme.README : base.resolve(decode(path)).normalize();
    if (target.isAbsolute() || target.startsWith("..")) {
      return "leaves the repository";
    }
    if (!Files.exists(target)) {
      return "no such file or directory";
    }
    if (anchor != null) {
      if (!target.toString().endsWith(".md")) {
        return "an anchor into a file that is not Markdown";
      }
      if (!Readme.read(target).anchors().contains(anchor)) {
        return "no heading with the anchor #" + anchor + " in " + target;
      }
    }
    return null;
  }

  private static String decode(String path) {
    return URLDecoder.decode(path.replace("+", "%2B"), UTF_8);
  }

  @Test
  void anchorsAreFormedAsGitHubFormsThem() {
    assertThat(Readme.anchor("1. What the plug-in checks and what it does not say"))
        .isEqualTo("1-what-the-plug-in-checks-and-what-it-does-not-say");
    assertThat(Readme.anchor("`ofe serve` with the check runner: `deploy/compose.yml`"))
        .isEqualTo("ofe-serve-with-the-check-runner-deploycomposeyml");
    assertThat(Readme.anchor("13. Performance job (PROJ-10)"))
        .isEqualTo("13-performance-job-proj-10");
  }

  /**
   * AC-17: every path, package and class the walk-through names exists. Spans with a {@code /} are
   * paths from the repository root; dotted lower-case names are packages (main or test sources);
   * capitalised identifiers are classes (a {@code .java} file of that name in {@code src/});
   * upper-case names and names with a file extension are files in the repository root.
   */
  @Test
  void everyNameTheWalkThroughGivesExists() throws IOException {
    List<String> spans = Readme.codeSpans(README.section("10."));
    List<String> missing = new ArrayList<>();
    List<String> checked = new ArrayList<>();
    List<String> sources;
    try (Stream<Path> files = Files.walk(Path.of("src"))) {
      sources =
          files.map(p -> String.valueOf(p.getFileName())).filter(n -> n.endsWith(".java")).toList();
    }
    for (String span : spans) {
      if (span.contains(" ") || span.contains("://")) {
        continue; // commands and ids
      }
      boolean exists;
      if (span.contains("/")) {
        exists = Files.exists(Path.of(span));
      } else if (span.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*){2,}")) {
        String dir = span.replace('.', '/');
        exists =
            Files.isDirectory(Path.of("src/main/java", dir))
                || Files.isDirectory(Path.of("src/test/java", dir));
      } else if (span.matches("[A-Z][a-z][A-Za-z0-9]*")) {
        exists = sources.contains(span + ".java");
      } else if (span.matches("[A-Z]+|[\\w-]+\\.(xml|md|json|yml|txt)")) {
        exists = Files.exists(Path.of(span));
      } else {
        continue; // a Maven element or another word
      }
      checked.add(span);
      if (!exists) {
        missing.add(span);
      }
    }
    assertThat(missing).as("names in section 10 that do not exist").isEmpty();
    assertThat(checked)
        .as("the walk-through names the test support, the sample and the places of the ids")
        .contains(
            "EngineHarness",
            "ManifestConsistency",
            "PinnedDefinitions",
            "JarContentRules",
            "SamplePlugin",
            "pom.xml",
            "NOTICE",
            "src/main/resources/META-INF/ofe/plugin-manifest.json",
            "src/test/sample/plugin/java/org/example/ofe/sample/SampleCheck.java");
  }

  /** AC-3: the definitions are named without a digest; the digests come from the manifest. */
  @Test
  void theProfileSectionContainsNoDigest() {
    Readme.Section profile = README.section("2.");
    Matcher m = DIGEST.matcher(profile.text());
    assertThat(m.find()).as("a SHA-256 value in section 2").isFalse();
    assertThat(profile.text())
        .contains("ofe checks list")
        .contains("plugin-manifest.json")
        .contains("artifacts/artifacts.json")
        .contains("ArtifactRef");
    for (String id :
        List.of(
            "https://open-fitness-framework.org/defs/xml-schema-conformity/1.0",
            "https://open-fitness-framework.org/defs/codelist-conformance/1.0",
            "https://open-fitness-framework.org/defs/xml-reference-resolution/1.0",
            "https://open-fitness-framework.org/defs/inspire-tn/link-node-geometry/1.0")) {
      assertThat(profile.text()).contains("`" + id + "`");
    }
    for (String fixture :
        List.of(
            "schema-error",
            "wrong-direction-code",
            "unknown-form-of-way",
            "dangling-node",
            "node-beyond")) {
      assertThat(profile.text()).contains("`" + fixture + "`");
    }
  }

  /** AC-8, EC-3: the OFE version and image the README names are the pinned ones. */
  @Test
  void theOfeVersionIsThePinnedOne() {
    String version = Objects.requireNonNull(System.getProperty("ofe.version"), "ofe.version");
    String text = String.join("\n", README.lines());
    assertThat(text).contains("**Minimum OFE version: " + version + "**");
    Matcher images = Pattern.compile("off-engine:([0-9][^\\s`\"]*)").matcher(text);
    int count = 0;
    while (images.find()) {
      assertThat(images.group(1)).as("OFE image tag in README.md").isEqualTo(version);
      count++;
    }
    assertThat(count).isPositive();
    assertThat(read("CHANGELOG.md")).contains("**" + version + "**");
  }

  /** AC-10: the measured figures exactly as recorded in docs/operations.md, section 13. */
  @Test
  void theMeasuredFiguresAreThoseOfTheOperationsDocument() {
    Readme operations = Readme.read(Path.of("docs/operations.md"));
    Readme.Section recorded = operations.section("13.");
    String limits = README.section("9.").text();
    List<String> table =
        recorded.prose().stream()
            .dropWhile(l -> !l.startsWith("**Measured figures**"))
            .filter(l -> l.startsWith("|"))
            .toList();
    assertThat(table).hasSizeGreaterThan(6);
    for (String row : table) {
      assertThat(limits).contains(row);
    }
    String header =
        recorded.prose().stream()
            .filter(l -> l.startsWith("**Measured figures**"))
            .findFirst()
            .orElseThrow();
    String run = header.substring(header.indexOf("The first full run"));
    assertThat(limits).contains(run);
    assertThat(limits)
        .contains("1 million road links")
        .contains("PROJ-14's worst case")
        .contains("built-in checks");
  }

  /**
   * PROJ-15 AC-12: section 9 says the example's runner sizing is measured in the runner layout, and
   * shows the runner layout's figures exactly as section 13 of docs/operations.md records them, or
   * both carry the note that they follow the first run on {@code main}.
   */
  @Test
  void theRunnerSizingIsMeasuredWithTheFiguresOfTheOperationsDocument() {
    Readme operations = Readme.read(Path.of("docs/operations.md"));
    List<String> recorded = runnerLayout(operations.section("13.").prose());
    String limits = README.section("9.").text();
    assertThat(limits)
        .doesNotContain("not measured in the runner")
        .contains("measured by the performance job at the design target")
        .contains("2 CPUs")
        .contains("two statements at once")
        .contains("512 MiB")
        .contains("`checkWorkerMaxHeap` 1 GiB")
        .contains("2 GiB")
        .contains("More CPUs help only together with a larger worker heap and container");
    assertThat(recorded).as("docs/operations.md section 13, runner layout").isNotEmpty();
    for (String line : recorded) {
      assertThat(limits).contains(line);
    }
    List<String> shown = runnerLayout(README.section("9.").prose());
    assertThat(shown).as("README section 9, runner layout").isNotEmpty();
    boolean pending = recorded.getFirst().contains("follow the first GitHub-hosted run on `main`");
    assertThat(shown.getFirst().contains("follow the first GitHub-hosted run on `main`"))
        .as("both carry the pending note, or neither")
        .isEqualTo(pending);
  }

  /**
   * The runner layout's figures: the sentence starting with {@code **Runner layout:**} up to the
   * end of its paragraph, and the table rows right after it.
   */
  private static List<String> runnerLayout(List<String> prose) {
    List<String> lines = new java.util.ArrayList<>();
    boolean in = false;
    for (String line : prose) {
      int at = line.indexOf("**Runner layout:**");
      if (!in && at >= 0) {
        in = true;
        String rest = line.substring(at);
        int end = rest.indexOf(". ", rest.indexOf("main"));
        lines.add(end < 0 ? rest : rest.substring(0, end + 1));
        continue;
      }
      if (in) {
        if (line.startsWith("|")) {
          lines.add(line);
        } else if (!line.isBlank() || lines.size() > 1) {
          break;
        }
      }
    }
    return lines;
  }

  /**
   * PROJ-16 AC-10: section 9 and section 13 of docs/operations.md explain both memory figures, and
   * carry either both the note that the full-size peak live heap follows the performance run on the
   * pull request's branch, or both the same figures; never one of each.
   */
  @Test
  void theLiveHeapFiguresAreTheSameInBothDocumentsOrBothPending() {
    Readme operations = Readme.read(Path.of("docs/operations.md"));
    String recordedText = operations.section("13.").text();
    String limits = README.section("9.").text();
    for (String text : List.of(recordedText, limits)) {
      assertThat(text)
          .contains("peak live heap")
          .contains("what the checks keep alive")
          .contains("80 % of `checkWorkerMaxHeap`")
          .contains("1.5 GiB heap limit")
          .contains("an effect of the heap limit, not of the checks");
    }
    List<String> recorded = liveHeap(operations.section("13.").prose());
    List<String> shown = liveHeap(README.section("9.").prose());
    assertThat(recorded).as("docs/operations.md section 13, peak live heap").isNotEmpty();
    assertThat(shown).as("README section 9, peak live heap").isNotEmpty();
    String note = "follow the performance run on this pull request's branch";
    boolean pending = recorded.getFirst().contains(note);
    assertThat(shown.getFirst().contains(note))
        .as("both carry the note, or neither")
        .isEqualTo(pending);
    if (!pending) {
      assertThat(shown).as("the same figures in both documents").isEqualTo(recorded);
    }
  }

  /**
   * The live heap figures: the paragraph starting with {@code **Peak live heap:**} and the table
   * rows right after it.
   */
  private static List<String> liveHeap(List<String> prose) {
    List<String> lines = new java.util.ArrayList<>();
    boolean in = false;
    for (String line : prose) {
      if (!in && line.startsWith("**Peak live heap:**")) {
        in = true;
        lines.add(line);
        continue;
      }
      if (in) {
        if (line.startsWith("|")) {
          lines.add(line);
        } else if (!line.isBlank() || lines.size() > 1) {
          break;
        }
      }
    }
    return lines;
  }

  /** AC-12: every group of NOTICE is listed with its title, and NOTICE is linked. */
  @Test
  void theThirdPartySectionListsEveryNoticeGroup() {
    String section = README.section("11.").text();
    List<String> groups =
        read("NOTICE").lines().filter(l -> l.matches("^\\d+\\. .+")).map(String::strip).toList();
    assertThat(groups).hasSizeGreaterThanOrEqualTo(5);
    for (String group : groups) {
      assertThat(section).contains("| " + group + " |");
    }
    assertThat(section).contains("](NOTICE)");
  }

  /** The runnable markers are HTML comments on their own line, so GitHub does not show them. */
  @Test
  void theRunnableMarkersDoNotRender() {
    List<Readme.Block> blocks = README.runnableBlocks();
    assertThat(blocks).hasSizeGreaterThanOrEqualTo(5);
    assertThat(blocks).anyMatch(b -> b.script().contains("ofe assess"));
    for (Readme.Block block : blocks) {
      assertThat(README.lines().get(block.line() - 1)).startsWith("<!-- ").endsWith(" -->");
      assertThat(block.script()).doesNotContain("./mvnw");
    }
  }

  /** AC-19: the runbook "New OFE release" names the README and the Compose example. */
  @Test
  void theRunbookNamesTheReadmeAndTheComposeExample() {
    String runbook =
        read("docs/operations.md")
            .lines()
            .filter(l -> l.startsWith("- **New OFE release:**"))
            .findFirst()
            .orElseThrow();
    assertThat(runbook).contains("README").contains("deploy/compose.yml");
  }

  private static String read(String file) {
    try {
      return Files.readString(Path.of(file), UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
