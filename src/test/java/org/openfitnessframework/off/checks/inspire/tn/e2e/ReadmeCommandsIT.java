package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.readme.Readme;
import org.openfitnessframework.off.core.jose.VerifiedReport;

/**
 * PROJ-11 AC-16: the README's runnable commands (the CLI path of section 7), read from the README
 * itself and run in the order written, in a fresh directory that holds what a working copy holds
 * after {@code ./mvnw package}: {@code artifacts/}, the end-to-end fixtures and the packaged
 * plug-in JAR in {@code target/}. {@code ofe} is a wrapper for the released {@code ofe} JAR the
 * build copied. Every block must exit as its marker says, and the report {@code ofe assess} writes
 * must verify with off-core against the JWKS the README exports and evaluate as the fixture's
 * decision. Commands that build the project ({@code ./mvnw …}) are not run.
 */
class ReadmeCommandsIT {

  private static final long TIMEOUT_SECONDS = 300;

  @Test
  void theRunnableCommandsOfTheReadmeWorkAsWritten(@TempDir Path dir) throws Exception {
    assumeFalse(
        System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows"),
        "the README's commands are POSIX shell; run them in WSL or Git Bash");
    Path work = prepare(dir);
    List<Readme.Block> blocks = Readme.read(Readme.README).runnableBlocks();
    assertThat(blocks).isNotEmpty();
    for (Readme.Block block : blocks) {
      Exit exit = run(dir, work, block);
      assertThat(exit.code())
          .as(
              "README.md line %d exits %d as the README says:%n%s%n--- stdout%n%s--- stderr%n%s",
              block.line(), block.exit(), block.script(), exit.stdout(), exit.stderr())
          .isEqualTo(block.exit());
    }

    // The report of `ofe assess`, verified with the JWKS the README exports
    List<String> assess = command(blocks, "ofe assess");
    List<String> export = command(blocks, "ofe keys export-jwks");
    String issuer = option(assess, "--issuer");
    Path report = work.resolve(option(assess, "--out"));
    Path jwks = work.resolve(option(export, "--out"));
    assertThat(option(export, "--issuer")).isEqualTo(issuer);
    Reports reports = Reports.fromJwks(E2e.read(jwks), issuer);
    byte[] jws = E2e.read(report);
    VerifiedReport verified = reports.verify(jws);
    CliPathIT.assertRecordPerRequirement(verified);

    String data = option(assess, "--data");
    E2e.Fixture fixture =
        E2e.ALL.stream()
            .filter(f -> data.equals(f.data().toString().replace('\\', '/')))
            .findFirst()
            .orElseThrow(() -> new AssertionError("ofe assess names no fixture: " + data));
    CliPathIT.assertDecision(reports.evaluate(jws, verified, new Ofe(work).method()), fixture);
  }

  /** The fresh directory: artifacts, fixtures, the plug-in JAR in target/, {@code bin/ofe}. */
  private static Path prepare(Path dir) throws IOException {
    Path work = Files.createDirectories(dir.resolve("work"));
    copyTree(E2e.ARTIFACTS, work.resolve("artifacts"));
    copyTree(E2e.FIXTURES, work.resolve(E2e.FIXTURES.toString()));
    Path jar = Path.of(E2e.property("plugin.jar"));
    Files.copy(
        jar, Files.createDirectories(work.resolve("target")).resolve(jar.getFileName().toString()));
    Path ofe = Files.createDirectories(dir.resolve("bin")).resolve("ofe");
    String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    String ofeJar = Path.of(E2e.property("ofe.jar")).toAbsolutePath().toString();
    Files.writeString(ofe, "#!/bin/sh\nexec '" + java + "' -jar '" + ofeJar + "' \"$@\"\n", UTF_8);
    Files.setPosixFilePermissions(ofe, PosixFilePermissions.fromString("rwxr-xr-x"));
    return work;
  }

  /**
   * The result of one block.
   *
   * @param code the exit code
   * @param stdout standard output
   * @param stderr standard error
   */
  private record Exit(int code, String stdout, String stderr) {}

  /** Runs one block as {@code sh -eu} in the working directory, without its build commands. */
  private static Exit run(Path dir, Path work, Readme.Block block) throws IOException {
    String script =
        block
            .script()
            .lines()
            .filter(l -> !l.strip().startsWith("./mvnw"))
            .reduce("", (a, b) -> a + b + "\n");
    Path file = Files.writeString(dir.resolve("block-" + block.line() + ".sh"), script, UTF_8);
    Path out = dir.resolve("block-" + block.line() + ".out");
    Path err = dir.resolve("block-" + block.line() + ".err");
    ProcessBuilder builder =
        new ProcessBuilder("sh", "-eu", file.toString())
            .directory(work.toFile())
            .redirectInput(ProcessBuilder.Redirect.from(Path.of("/dev/null").toFile()))
            .redirectOutput(out.toFile())
            .redirectError(err.toFile());
    String path = System.getenv("PATH");
    builder
        .environment()
        .put("PATH", dir.resolve("bin") + (path == null ? "" : java.io.File.pathSeparator + path));
    Process process = builder.start();
    try {
      if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new AssertionError("README.md line " + block.line() + " timed out");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted", e);
    }
    return new Exit(
        process.exitValue(), Files.readString(out, UTF_8), Files.readString(err, UTF_8));
  }

  /** The words of the first command that starts with a prefix, continuation lines joined. */
  private static List<String> command(List<Readme.Block> blocks, String prefix) {
    for (Readme.Block block : blocks) {
      for (String line : block.script().replace("\\\n", " ").split("\n", -1)) {
        if (line.strip().startsWith(prefix)) {
          return List.of(line.strip().split("\\s+"));
        }
      }
    }
    throw new AssertionError("README.md has no runnable command " + prefix);
  }

  /** The value after an option. */
  private static String option(List<String> words, String name) {
    int i = words.indexOf(name);
    if (i < 0 || i + 1 >= words.size()) {
      throw new AssertionError("the command has no " + name + ": " + words);
    }
    return words.get(i + 1);
  }

  private static void copyTree(Path from, Path to) throws IOException {
    List<Path> paths = new ArrayList<>();
    try (Stream<Path> walk = Files.walk(from)) {
      walk.forEach(paths::add);
    }
    for (Path p : paths) {
      Path target = to.resolve(from.relativize(p).toString());
      if (Files.isDirectory(p)) {
        Files.createDirectories(target);
      } else {
        try {
          Files.copy(p, target);
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      }
    }
  }
}
