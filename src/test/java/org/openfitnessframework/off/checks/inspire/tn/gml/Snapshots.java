package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds small snapshots in a temporary directory and reads them. */
final class Snapshots {

  static final String GML = "http://www.opengis.net/gml/3.2";

  /** Namespace declarations used by the inline test documents. */
  static final String NS =
      " xmlns:gml=\"http://www.opengis.net/gml/3.2\""
          + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
          + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
          + " xmlns:wfs=\"http://www.opengis.net/wfs/2.0\""
          + " xmlns:tn=\"urn:x-test:tn\""
          + " xmlns:base=\"urn:x-test:base\"";

  private final Path root;
  private final Map<String, byte[]> files = new LinkedHashMap<>();

  private Snapshots(Path root) {
    this.root = root;
  }

  static Snapshots in(Path root) {
    return new Snapshots(root);
  }

  Snapshots file(String path, String content) {
    return file(path, content.getBytes(StandardCharsets.UTF_8));
  }

  Snapshots file(String path, byte[] content) {
    files.put(path, content);
    return this;
  }

  /** Writes the files and returns a directory snapshot that lists all of them. */
  SnapshotFiles directory() {
    return directory(new ArrayList<>(files.keySet()));
  }

  /** Writes the files and returns a directory snapshot that lists the given paths. */
  SnapshotFiles directory(List<String> listed) {
    write();
    return SnapshotFiles.of(root, listed);
  }

  /** Writes the files and returns a single-file snapshot of one of them. */
  SnapshotFiles single(String path) {
    write();
    return SnapshotFiles.of(root.resolve(path), List.of());
  }

  private void write() {
    try {
      for (Map.Entry<String, byte[]> e : files.entrySet()) {
        Path p = root.resolve(e.getKey());
        Files.createDirectories(p.getParent());
        Files.write(p, e.getValue());
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static Streamed read(SnapshotFiles files) {
    try {
      return Streamed.read(GmlReader.create(), files);
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  static Streamed read(List<IdentifierRule> rules, SnapshotFiles files) {
    try {
      return Streamed.read(GmlReader.withRules(rules), files);
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  /** Reads one inline document as the single file {@code data.gml}. */
  static Streamed readOne(Path dir, String content) {
    return read(in(dir).file("data.gml", content).single("data.gml"));
  }

  /** A feature collection with the test namespaces around the members. */
  static String collection(String members) {
    return "<wfs:FeatureCollection" + NS + ">" + members + "</wfs:FeatureCollection>";
  }
}
