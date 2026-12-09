package org.openfitnessframework.off.checks.inspire.tn.e2e;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.DecisionResult;

/**
 * The example profile, the end-to-end fixtures and what evaluating each fixture's report against
 * the profile must give (PROJ-9 AC-1, AC-4, AC-5).
 */
final class E2e {

  private E2e() {}

  /**
   * The artifact directory: schema bundle, codelist snapshots and the example profile. {@code
   * artifacts/} of the working copy, or the unpacked artifacts archive of a release run (system
   * property {@code ofe.e2e.artifactDir}, set by the release workflow's service-path gate, PROJ-12
   * AC-3).
   */
  static final Path ARTIFACTS = Path.of(System.getProperty("ofe.e2e.artifactDir", "artifacts"));

  /** The example profile. */
  static final Path PROFILE_FILE = ARTIFACTS.resolve("profiles/inspire-tn-road-routing-1.json");

  /** The example profile's id. */
  static final String PROFILE_ID =
      "https://open-fitness-framework.org/profiles/inspire-tn-road-routing/1";

  /** The fixtures. */
  static final Path FIXTURES = Path.of("src", "test", "resources", "fixtures", "e2e");

  /** The requirement ids of the example profile, in profile order. */
  static final List<String> REQUIREMENTS =
      List.of(
          "schema-valid", "routing-codes", "descriptive-codes", "references", "link-node-geometry");

  /** The issuer of the end-to-end reports. */
  static final String ISSUER = "https://ofe.test.example/issuer";

  /**
   * One fixture and what the example profile must decide for it (AC-5).
   *
   * @param name the fixture's folder
   * @param files the snapshot's files; one file is a single-file snapshot
   * @param unmet the requirement that is not met, or {@code null}
   */
  record Fixture(String name, List<String> files, @Nullable String unmet) {

    /**
     * The decision the example profile must give.
     *
     * @return FIT without an unmet requirement, otherwise NOT_FIT
     */
    DecisionResult decision() {
      return unmet == null ? DecisionResult.FIT : DecisionResult.NOT_FIT;
    }

    /**
     * The snapshot: the file of a single-file fixture, the folder of a split one.
     *
     * @return the path
     */
    Path data() {
      Path folder = FIXTURES.resolve(name);
      return files.size() == 1 ? folder.resolve(files.getFirst()) : folder;
    }
  }

  private static final List<String> ONE = List.of("road-network.gml");

  /** The eight fixtures: the valid base and its seven variants, in the order of AC-4. */
  static final List<Fixture> ALL =
      List.of(
          new Fixture("valid", ONE, null),
          new Fixture("schema-error", ONE, "schema-valid"),
          new Fixture("wrong-direction-code", ONE, "routing-codes"),
          new Fixture("unknown-form-of-way", ONE, "descriptive-codes"),
          new Fixture("dangling-node", ONE, "references"),
          new Fixture("node-within", ONE, null),
          new Fixture("node-beyond", ONE, "link-node-geometry"),
          new Fixture(
              "split",
              List.of("network-properties.gml", "road-links.gml", "road-nodes.gml"),
              null));

  /**
   * A fixture by name.
   *
   * @param name the name
   * @return the fixture
   */
  static Fixture fixture(String name) {
    return ALL.stream()
        .filter(f -> f.name().equals(name))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("no fixture " + name));
  }

  /**
   * The example profile's bytes.
   *
   * @return the bytes
   */
  static byte[] profileBytes() {
    return read(PROFILE_FILE);
  }

  /**
   * The example profile's ArtifactRef: its id and the SHA-256 of its bytes.
   *
   * @return the reference
   */
  static ArtifactRef profileRef() {
    return new ArtifactRef(PROFILE_ID, Digests.sha256(profileBytes()));
  }

  /**
   * Reads a file.
   *
   * @param file the file
   * @return its bytes
   */
  static byte[] read(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * A required system property, set by the POM for the tests.
   *
   * @param name the name
   * @return the value
   */
  static String property(String name) {
    String value = System.getProperty(name);
    return Objects.requireNonNull(
        value == null || value.isBlank() ? null : value,
        () -> "system property " + name + " is not set: run the tests through ./mvnw verify");
  }
}
