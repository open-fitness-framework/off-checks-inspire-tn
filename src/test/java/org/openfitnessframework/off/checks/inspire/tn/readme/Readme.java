package org.openfitnessframework.off.checks.inspire.tn.readme;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Markdown file as the README tests read it (PROJ-11 AC-16, AC-17): its headings with the anchors
 * GitHub forms for them, its level-2 sections, its links, inline code spans and the command blocks
 * marked as runnable. Fenced code blocks are skipped for everything but the runnable blocks.
 */
public final class Readme {

  /** The README of this repository, relative to the working directory of the tests. */
  public static final Path README = Path.of("README.md");

  /** The marker of a runnable block: an HTML comment, which GitHub does not render. */
  static final Pattern MARKER = Pattern.compile("^<!-- readme-test: run(?:, exit (\\d+))? -->$");

  private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
  private static final Pattern LINK = Pattern.compile("!?\\[([^\\]]*)\\]\\(([^)\\s]+)\\)");
  private static final Pattern CODE = Pattern.compile("`([^`]+)`");

  /**
   * One heading.
   *
   * @param level 1 to 6
   * @param text the heading text as written
   * @param anchor the anchor GitHub forms, without {@code #}
   */
  public record Heading(int level, String text, String anchor) {}

  /**
   * One level-2 section: its heading and the lines up to the next level-2 heading, fenced code
   * blocks blanked out.
   *
   * @param title the heading text
   * @param prose the lines outside fenced code blocks
   */
  public record Section(String title, List<String> prose) {

    /**
     * The section's prose as one text.
     *
     * @return the lines joined with newlines
     */
    public String text() {
      return String.join("\n", prose);
    }
  }

  /**
   * A command block marked as runnable.
   *
   * @param line the 1-based line of the marker
   * @param exit the exit code the README states for the block (0 unless the marker says another)
   * @param script the block's lines
   */
  public record Block(int line, int exit, String script) {}

  private final Path file;
  private final List<String> lines;
  private final boolean[] fenced;

  private Readme(Path file, List<String> lines) {
    this.file = file;
    this.lines = List.copyOf(lines);
    this.fenced = new boolean[lines.size()];
    boolean inside = false;
    for (int i = 0; i < lines.size(); i++) {
      boolean fence = lines.get(i).strip().startsWith("```");
      fenced[i] = inside || fence;
      if (fence) {
        inside = !inside;
      }
    }
  }

  /**
   * Reads a Markdown file.
   *
   * @param file the file
   * @return the parsed file
   */
  public static Readme read(Path file) {
    try {
      return new Readme(file, Files.readAllLines(file, UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * The file this was read from.
   *
   * @return the path
   */
  public Path file() {
    return file;
  }

  /**
   * Every line of the file.
   *
   * @return the lines
   */
  public List<String> lines() {
    return lines;
  }

  /**
   * The headings outside fenced code blocks, in order, with GitHub's anchors (a repeated anchor
   * gets {@code -1}, {@code -2}, …).
   *
   * @return the headings
   */
  public List<Heading> headings() {
    List<Heading> headings = new ArrayList<>();
    Map<String, Integer> seen = new HashMap<>();
    for (int i = 0; i < lines.size(); i++) {
      if (fenced[i]) {
        continue;
      }
      Matcher m = HEADING.matcher(lines.get(i));
      if (m.matches()) {
        String base = anchor(m.group(2));
        int count = seen.merge(base, 1, Integer::sum);
        String anchor = count == 1 ? base : base + "-" + (count - 1);
        headings.add(new Heading(m.group(1).length(), m.group(2), anchor));
      }
    }
    return headings;
  }

  /**
   * The anchors of all headings.
   *
   * @return the anchors
   */
  public Set<String> anchors() {
    Set<String> anchors = new LinkedHashSet<>();
    headings().forEach(h -> anchors.add(h.anchor()));
    return anchors;
  }

  /**
   * The anchor GitHub forms for a heading: the text without Markdown code and link syntax, in lower
   * case, without punctuation other than {@code -} and {@code _}, spaces as {@code -}.
   *
   * @param heading the heading text
   * @return the anchor without {@code #}
   */
  public static String anchor(String heading) {
    String text = LINK.matcher(heading).replaceAll("$1").replace("`", "");
    StringBuilder anchor = new StringBuilder();
    text.toLowerCase(Locale.ROOT)
        .codePoints()
        .forEach(c -> {
          if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
            anchor.appendCodePoint(c);
          } else if (c == ' ') {
            anchor.append('-');
          }
        });
    return anchor.toString();
  }

  /**
   * The level-2 sections, in order.
   *
   * @return the sections
   */
  public List<Section> sections() {
    List<Section> sections = new ArrayList<>();
    String title = null;
    List<String> prose = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i);
      if (!fenced[i] && line.startsWith("## ")) {
        if (title != null) {
          sections.add(new Section(title, prose));
        }
        title = line.substring(3).strip();
        prose = new ArrayList<>();
      } else if (title != null) {
        prose.add(fenced[i] ? "" : line);
      }
    }
    if (title != null) {
      sections.add(new Section(title, prose));
    }
    return sections;
  }

  /**
   * The section whose title starts with a prefix.
   *
   * @param prefix for example {@code "10."}
   * @return the section
   */
  public Section section(String prefix) {
    return sections().stream()
        .filter(s -> s.title().startsWith(prefix))
        .findFirst()
        .orElseThrow(() -> new AssertionError(file + " has no section " + prefix));
  }

  /**
   * The targets of all links and images outside fenced code blocks and inline code.
   *
   * @return the targets as written
   */
  public List<String> links() {
    List<String> links = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      if (fenced[i]) {
        continue;
      }
      String line = lines.get(i).replaceAll("`[^`]*`(?!\\])", "``");
      Matcher m = LINK.matcher(line);
      while (m.find()) {
        links.add(m.group(2));
      }
    }
    return links;
  }

  /**
   * The inline code spans of a section's prose, in order.
   *
   * @param section the section
   * @return the spans' contents
   */
  public static List<String> codeSpans(Section section) {
    List<String> spans = new ArrayList<>();
    Matcher m = CODE.matcher(section.text());
    while (m.find()) {
      spans.add(m.group(1));
    }
    return spans;
  }

  /**
   * The command blocks marked as runnable, in order: each marker must be directly followed by a
   * fenced {@code sh} block.
   *
   * @return the blocks
   */
  public List<Block> runnableBlocks() {
    List<Block> blocks = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      Matcher m = MARKER.matcher(lines.get(i).strip());
      if (fenced[i] || !m.matches()) {
        if (!fenced[i] && lines.get(i).contains("readme-test")) {
          throw new AssertionError(file + ":" + (i + 1) + ": malformed marker " + lines.get(i));
        }
        continue;
      }
      if (i + 1 >= lines.size() || !lines.get(i + 1).strip().equals("```sh")) {
        throw new AssertionError(
            file + ":" + (i + 1) + ": a runnable marker must be followed by a ```sh block");
      }
      List<String> script = new ArrayList<>();
      int j = i + 2;
      while (j < lines.size() && !lines.get(j).strip().equals("```")) {
        script.add(lines.get(j));
        j++;
      }
      if (j >= lines.size()) {
        throw new AssertionError(file + ":" + (i + 1) + ": the runnable block is not closed");
      }
      int exit = m.group(1) == null ? 0 : Integer.parseInt(m.group(1));
      blocks.add(new Block(i + 1, exit, String.join("\n", script) + "\n"));
    }
    return blocks;
  }
}
