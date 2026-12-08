package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.RecordedFile;

/** SHA-256 of generated files and the comparison with the recorded values (PROJ-10 AC-8). */
final class FileDigests {

  private FileDigests() {}

  /**
   * The SHA-256 of each file, computed on several threads.
   *
   * @param dir the directory
   * @param files the file names
   * @param threads how many files are hashed at once
   * @return per file name its digest, in the order given
   * @throws IOException if a file cannot be read
   */
  static Map<String, String> sha256(Path dir, List<String> files, int threads) throws IOException {
    ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, threads));
    try {
      List<Future<String>> futures = new ArrayList<>();
      for (String f : files) {
        futures.add(pool.submit(() -> sha256(dir.resolve(f))));
      }
      Map<String, String> digests = new LinkedHashMap<>();
      for (int i = 0; i < files.size(); i++) {
        digests.put(files.get(i), futures.get(i).get());
      }
      return digests;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("hashing interrupted", e);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof IOException io) {
        throw io;
      }
      throw new IOException("hashing failed", e.getCause());
    } finally {
      pool.shutdownNow();
    }
  }

  static String sha256(Path file) throws IOException {
    MessageDigest md;
    try {
      md = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    byte[] buffer = new byte[1 << 20];
    try (InputStream in = Files.newInputStream(file)) {
      int n;
      while ((n = in.read(buffer)) > 0) {
        md.update(buffer, 0, n);
      }
    }
    return HexFormat.of().formatHex(md.digest());
  }

  /**
   * Compares a generated directory with the record: the same file names, sizes and digests.
   *
   * @param dir the directory with exactly the generated files
   * @param recorded the record
   * @param threads how many files are hashed at once
   * @return one line per difference, naming the file; empty if all match
   * @throws IOException if the directory cannot be read
   */
  static List<String> compare(Path dir, Recorded recorded, int threads) throws IOException {
    List<String> problems = new ArrayList<>();
    TreeSet<String> present = new TreeSet<>();
    try (Stream<Path> list = Files.list(dir)) {
      list.filter(Files::isRegularFile).forEach(p -> present.add(String.valueOf(p.getFileName())));
    }
    List<String> toHash = new ArrayList<>();
    for (RecordedFile f : recorded.files()) {
      if (!present.remove(f.name())) {
        problems.add(f.name() + ": missing (recorded with " + f.bytes() + " bytes)");
      } else {
        toHash.add(f.name());
      }
    }
    for (String extra : present) {
      problems.add(extra + ": not in the recorded dataset");
    }
    Map<String, String> digests = sha256(dir, toHash, threads);
    for (RecordedFile f : recorded.files()) {
      String actual = digests.get(f.name());
      if (actual == null) {
        continue;
      }
      long size = Files.size(dir.resolve(f.name()));
      if (!actual.equals(f.sha256())) {
        problems.add(
            f.name()
                + ": SHA-256 "
                + actual
                + " ("
                + size
                + " bytes) differs from the recorded "
                + f.sha256()
                + " ("
                + f.bytes()
                + " bytes)");
      }
    }
    return problems;
  }
}
