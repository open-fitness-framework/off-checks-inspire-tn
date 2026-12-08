package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.openfitnessframework.off.core.canon.Jcs;

/**
 * The CLI path (PROJ-9 AC-7 to AC-9): a plug-in directory with the packaged plug-in JAR, a signing
 * key generated at test time with {@code ofe keys generate}, its JWKS, and {@code ofe assess} with
 * the example profile and {@code artifacts/} as artifact directory.
 */
final class CliRun {

  /** The asset of every fixture. */
  static final String ASSET_ID = "https://data.example.org/tn/road-network";

  /** The representation of every fixture. */
  static final String REPRESENTATION_ID = ASSET_ID + "/gml";

  private final Path work;
  private final Ofe ofe;
  private final Path plugins;
  private final Path pluginJar;
  private final Path key;

  /**
   * Prepares the plug-in directory and the issuer key.
   *
   * @param work an empty working folder
   */
  CliRun(Path work) {
    this.work = work.toAbsolutePath();
    this.ofe = new Ofe(this.work);
    Path jar = Path.of(E2e.property("plugin.jar"));
    try {
      plugins = Files.createDirectories(this.work.resolve("plugins"));
      pluginJar =
          Files.copy(
              jar,
              plugins.resolve(String.valueOf(jar.getFileName())),
              StandardCopyOption.COPY_ATTRIBUTES);
      key = Files.createDirectories(this.work.resolve("keys")).resolve("signing-key.jwk");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    ofe.run("keys", "generate", "--issuer", E2e.ISSUER, "--out", key.toString()).ok();
  }

  /**
   * The ofe process runner.
   *
   * @return the runner
   */
  Ofe ofe() {
    return ofe;
  }

  /**
   * The plug-in directory.
   *
   * @return the path
   */
  Path plugins() {
    return plugins;
  }

  /**
   * The plug-in JAR in the plug-in directory.
   *
   * @return the path
   */
  Path pluginJar() {
    return pluginJar;
  }

  /**
   * The issuer's JWKS ({@code ofe keys export-jwks}), exported once.
   *
   * @return the JWKS bytes
   */
  byte[] jwks() {
    Path jwks = work.resolve("jwks.json");
    if (Files.exists(jwks)) {
      return E2e.read(jwks);
    }
    ofe.run(
            "keys",
            "export-jwks",
            "--issuer",
            E2e.ISSUER,
            "--signing-key",
            key.toString(),
            "--out",
            jwks.toString())
        .ok();
    return E2e.read(jwks);
  }

  /**
   * {@code ofe assess} of one fixture with the example profile.
   *
   * @param fixture the fixture
   * @return the exit and the report file
   */
  Assessed assess(E2e.Fixture fixture) {
    Path report = work.resolve(fixture.name() + ".report.jws");
    Ofe.Exit exit =
        ofe.run(
            "assess",
            "--issuer",
            E2e.ISSUER,
            "--signing-key",
            key.toString(),
            "--plugin-dir",
            plugins.toString(),
            "--artifact-dir",
            E2e.ARTIFACTS.toAbsolutePath().toString(),
            "--profile",
            new String(Jcs.write(E2e.profileRef().toJson()).value(), UTF_8),
            "--data",
            fixture.data().toAbsolutePath().toString(),
            "--asset-id",
            ASSET_ID,
            "--representation-id",
            REPRESENTATION_ID,
            "--snapshot-id",
            snapshotId(fixture),
            "--out",
            report.toString());
    return new Assessed(exit, report);
  }

  /**
   * The snapshot id of a fixture.
   *
   * @param fixture the fixture
   * @return the id
   */
  static String snapshotId(E2e.Fixture fixture) {
    return ASSET_ID + "/snapshots/" + fixture.name();
  }

  /**
   * The result of {@code ofe assess}.
   *
   * @param exit the process exit
   * @param report the report file
   */
  record Assessed(Ofe.Exit exit, Path report) {

    /**
     * The report bytes.
     *
     * @return the JWS
     */
    byte[] jws() {
      exit.ok();
      return E2e.read(report);
    }
  }
}
