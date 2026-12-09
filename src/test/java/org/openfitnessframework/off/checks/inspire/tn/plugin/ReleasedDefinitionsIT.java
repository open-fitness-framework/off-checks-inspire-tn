package org.openfitnessframework.off.checks.inspire.tn.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * PROJ-12 AC-14 against the packaged plug-in JAR: every definition recorded by a release
 * preparation is in the JAR with exactly the recorded bytes (or its removal is noted in {@code
 * CHANGELOG.md}).
 */
class ReleasedDefinitionsIT {

  @Test
  void theReleasedDefinitionsAreUnchangedInTheJar() throws IOException {
    PluginJar jar = PluginJar.read(Path.of(System.getProperty("plugin.jar", "missing")));
    assertThat(
            ReleasedDefinitions.check(
                jar.name(),
                ReleasedDefinitions.inJar(jar),
                Files.readAllBytes(Path.of(ReleasedDefinitions.RECORD)),
                Files.readAllBytes(Path.of("CHANGELOG.md"))))
        .isEmpty();
    assertThat(ReleasedDefinitions.inJar(jar)).hasSize(4);
  }
}
