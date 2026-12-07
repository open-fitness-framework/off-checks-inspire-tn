package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.engine.spi.CheckContext;

/**
 * The files of a snapshot that are read, in reading order.
 *
 * <p>A directory snapshot reads exactly the listed files ({@code CheckContext.files()}), each once,
 * in ascending order of their snapshot-relative paths by Unicode code points; a file in the
 * directory that is not listed is never opened. A single-file snapshot reads exactly that file; its
 * snapshot-relative path is its file name, and relative references resolve against its directory.
 */
public final class SnapshotFiles {

  private final Path snapshot;
  private final boolean singleFile;
  private final List<String> paths;
  private final Set<String> listed;

  private SnapshotFiles(Path snapshot, boolean singleFile, List<String> paths) {
    this.snapshot = snapshot;
    this.singleFile = singleFile;
    this.paths = List.copyOf(paths);
    this.listed = Set.copyOf(paths);
  }

  /**
   * The files of a check's snapshot.
   *
   * @param context the check context
   * @return the files
   */
  public static SnapshotFiles of(CheckContext context) {
    return of(context.snapshot(), context.files());
  }

  /**
   * The files of a snapshot. If {@code files} is empty and {@code snapshot} is not a directory, the
   * snapshot is a single file.
   *
   * @param snapshot the snapshot root: a single file or a directory
   * @param files for a directory snapshot the listed files, relative, {@code /} as separator
   * @return the files
   */
  public static SnapshotFiles of(Path snapshot, List<String> files) {
    Objects.requireNonNull(snapshot, "snapshot");
    Objects.requireNonNull(files, "files");
    if (files.isEmpty() && !Files.isDirectory(snapshot)) {
      Path name = snapshot.getFileName();
      return new SnapshotFiles(
          snapshot, true, List.of(name == null ? snapshot.toString() : name.toString()));
    }
    TreeSet<String> sorted = new TreeSet<>(Xml::compareCodePoints);
    for (String file : files) {
      sorted.add(Objects.requireNonNull(file, "file"));
    }
    return new SnapshotFiles(snapshot, false, new ArrayList<>(sorted));
  }

  /**
   * The snapshot-relative paths of the files that are read, in reading order.
   *
   * @return the paths
   */
  public List<String> paths() {
    return paths;
  }

  /**
   * Whether a snapshot-relative path is one of the snapshot's listed files.
   *
   * @param path the path, {@code /} as separator
   * @return {@code true} if it is read
   */
  public boolean isListed(String path) {
    return listed.contains(path);
  }

  /**
   * Whether the snapshot is a single file.
   *
   * @return {@code true} for a single-file snapshot
   */
  public boolean isSingleFile() {
    return singleFile;
  }

  /**
   * The file of a listed path if it may be opened: inside the snapshot root, no symbolic link on
   * the way, a regular file.
   *
   * @param path a listed path
   * @return the file, or {@code null} if it must not or cannot be opened
   */
  @Nullable Path resolve(String path) {
    if (singleFile) {
      return Files.isRegularFile(snapshot) ? snapshot : null;
    }
    if (path.isEmpty() || path.startsWith("/")) {
      return null;
    }
    List<String> segments = new ArrayList<>();
    for (String segment : path.split("/", -1)) {
      if (segment.isEmpty() || segment.equals(".")) {
        continue;
      }
      if (segment.equals("..")) {
        if (segments.isEmpty()) {
          return null;
        }
        segments.remove(segments.size() - 1);
      } else {
        segments.add(segment);
      }
    }
    if (segments.isEmpty()) {
      return null;
    }
    Path current = snapshot;
    BasicFileAttributes attributes = null;
    try {
      for (String segment : segments) {
        Path next = current.resolve(segment);
        if (!next.normalize().startsWith(current.normalize()) || next.equals(current)) {
          return null;
        }
        current = next;
        attributes =
            Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink()) {
          return null;
        }
      }
    } catch (IOException | RuntimeException e) {
      return null;
    }
    return attributes != null && attributes.isRegularFile() ? current : null;
  }

  /**
   * Opens a resolved file; in a directory snapshot without following a symbolic link.
   *
   * @param file the resolved file
   * @return the stream
   * @throws IOException if it cannot be opened
   */
  InputStream open(Path file) throws IOException {
    return singleFile
        ? Files.newInputStream(file)
        : Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
  }
}
