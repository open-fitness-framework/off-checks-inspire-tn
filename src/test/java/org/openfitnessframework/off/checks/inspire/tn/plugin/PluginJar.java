package org.openfitnessframework.off.checks.inspire.tn.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * The entries of a plug-in JAR, read once as a zip archive (nothing is extracted, no class is
 * loaded).
 */
public final class PluginJar {

  private final Path file;
  private final Map<String, byte @Nullable []> entries;

  private PluginJar(Path file, Map<String, byte @Nullable []> entries) {
    this.file = file;
    this.entries = Collections.unmodifiableMap(entries);
  }

  /**
   * Reads a JAR.
   *
   * @param file the JAR
   * @return the entries in archive order
   * @throws AssertionError if the file does not exist
   */
  public static PluginJar read(Path file) {
    if (!Files.isRegularFile(file)) {
      throw new AssertionError("the plug-in JAR does not exist: " + file.toAbsolutePath());
    }
    Map<String, byte @Nullable []> entries = new LinkedHashMap<>();
    try (ZipFile zip = new ZipFile(file.toFile())) {
      for (ZipEntry entry : Collections.list(zip.entries())) {
        if (entry.isDirectory()) {
          entries.put(entry.getName(), null);
        } else {
          try (InputStream in = zip.getInputStream(entry)) {
            entries.put(entry.getName(), in.readAllBytes());
          }
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException("the plug-in JAR cannot be read: " + file, e);
    }
    return new PluginJar(file, entries);
  }

  /**
   * The JAR file.
   *
   * @return the path
   */
  public Path file() {
    return file;
  }

  /**
   * The JAR's file name, used in every message.
   *
   * @return the file name
   */
  public String name() {
    return String.valueOf(file.getFileName());
  }

  /**
   * All entry names, in archive order; directory entries end with {@code /}.
   *
   * @return the names
   */
  public List<String> names() {
    return List.copyOf(entries.keySet());
  }

  /**
   * Whether the JAR has a file entry (not a directory entry) of this name.
   *
   * @param name the entry name
   * @return {@code true} for a file entry
   */
  public boolean hasFile(String name) {
    return entries.get(name) != null;
  }

  /**
   * Whether the name is a directory of the JAR: a directory entry, or a prefix of other entries.
   *
   * @param name the name without trailing {@code /}
   * @return {@code true} for a directory
   */
  public boolean isDirectory(String name) {
    String prefix = name.endsWith("/") ? name : name + "/";
    return entries.keySet().stream().anyMatch(n -> n.startsWith(prefix));
  }

  /**
   * The bytes of a file entry.
   *
   * @param name the entry name
   * @return a copy of the bytes, or {@code null} if there is no such file entry
   */
  public byte @Nullable [] bytes(String name) {
    byte[] bytes = entries.get(name);
    return bytes == null ? null : bytes.clone();
  }

  /**
   * The main attributes of {@code META-INF/MANIFEST.MF}.
   *
   * @return the attributes, empty without a manifest
   */
  public Attributes mainAttributes() {
    byte[] bytes = entries.get("META-INF/MANIFEST.MF");
    if (bytes == null) {
      return new Attributes();
    }
    try {
      return new Manifest(new java.io.ByteArrayInputStream(bytes)).getMainAttributes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String toString() {
    return name();
  }
}
