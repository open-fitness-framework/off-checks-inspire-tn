package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jspecify.annotations.Nullable;

/**
 * A schema bundle: a ZIP whose entries are schema files at the path of their URL without the scheme
 * ({@code <host>/<path>}). It is read in memory only, never extracted, and hardened: entry names
 * must be relative and plain, each at most once, at most {@link #MAX_ENTRIES} entries and {@link
 * #MAX_BYTES} uncompressed bytes in total.
 */
final class SchemaBundle {

  /** The most entries a bundle may have. */
  static final int MAX_ENTRIES = 10_000;

  /** The most bytes the entries may uncompress to in total (256 MiB). */
  static final long MAX_BYTES = 256L * 1024 * 1024;

  private final Map<String, byte[]> entries;

  private SchemaBundle(Map<String, byte[]> entries) {
    this.entries = entries;
  }

  /** A bundle, or why the bytes are not one. */
  record Read(@Nullable SchemaBundle bundle, @Nullable BundleProblem problem) {}

  /**
   * Reads a bundle.
   *
   * @param zip the bytes of the artifact
   * @return the bundle or the problem
   * @throws InterruptedException if the thread was interrupted
   */
  static Read read(byte[] zip) throws InterruptedException {
    return read(zip, MAX_ENTRIES, MAX_BYTES);
  }

  static Read read(byte[] zip, int maxEntries, long maxBytes) throws InterruptedException {
    if (!startsWithZipSignature(zip)) {
      return problem(BundleProblem.Detail.NOT_A_ZIP, null);
    }
    Map<String, byte[]> entries = new HashMap<>();
    Set<String> names = new HashSet<>();
    long total = 0;
    int count = 0;
    byte[] buffer = new byte[64 * 1024];
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      ZipEntry e;
      while ((e = in.getNextEntry()) != null) {
        if (Thread.interrupted()) {
          throw new InterruptedException("reading the schema bundle was interrupted");
        }
        String name = e.getName();
        if (++count > maxEntries) {
          return problem(BundleProblem.Detail.TOO_MANY_ENTRIES, null);
        }
        if (!isAllowedName(name)) {
          return problem(BundleProblem.Detail.ENTRY_NAME_NOT_ALLOWED, name);
        }
        String key = normalize(name);
        if (!names.add(key)) {
          return problem(BundleProblem.Detail.DUPLICATE_ENTRY, name);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int n;
        while ((n = in.read(buffer)) > 0) {
          total += n;
          if (total > maxBytes) {
            return problem(BundleProblem.Detail.TOO_LARGE, name);
          }
          bytes.write(buffer, 0, n);
        }
        if (!e.isDirectory()) {
          entries.put(key, bytes.toByteArray());
        }
      }
    } catch (InterruptedIOException e) {
      throw new InterruptedException("reading the schema bundle was interrupted");
    } catch (IOException | RuntimeException e) {
      return problem(BundleProblem.Detail.NOT_A_ZIP, null);
    }
    return new Read(new SchemaBundle(entries), null);
  }

  private static Read problem(BundleProblem.Detail detail, @Nullable String entry) {
    return new Read(null, BundleProblem.zip(detail, entry));
  }

  /** Local file header or end of central directory (an empty archive). */
  private static boolean startsWithZipSignature(byte[] zip) {
    return zip.length >= 4
        && zip[0] == 'P'
        && zip[1] == 'K'
        && ((zip[2] == 3 && zip[3] == 4) || (zip[2] == 5 && zip[3] == 6));
  }

  /** Not empty, not absolute, no {@code ..}, no backslash. */
  static boolean isAllowedName(String name) {
    if (name.isEmpty() || name.startsWith("/") || name.contains("..") || name.contains("\\")) {
      return false;
    }
    return !(name.length() >= 2 && name.charAt(1) == ':');
  }

  /** The host part (first segment) in lower case, as {@link BundleUrls#key}. */
  private static String normalize(String name) {
    int slash = name.indexOf('/');
    return slash < 0
        ? name.toLowerCase(Locale.ROOT)
        : name.substring(0, slash).toLowerCase(Locale.ROOT) + name.substring(slash);
  }

  /**
   * The bytes of a schema.
   *
   * @param key the key ({@link BundleUrls#key})
   * @return the bytes, or {@code null} if the bundle does not contain it
   */
  byte @Nullable [] get(String key) {
    return entries.get(key);
  }

  /**
   * The number of files in the bundle.
   *
   * @return the count
   */
  int size() {
    return entries.size();
  }
}
