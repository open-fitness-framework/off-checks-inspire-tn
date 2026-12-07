package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Strings stored compactly as UTF-8 in large byte chunks, numbered in the order they are added.
 * Saves the object overhead of millions of small strings; a string is created again on access.
 */
final class StringStore {

  // below half of the smallest G1 region, so that chunks are never humongous objects
  private static final int CHUNK = 1 << 18;

  private final List<byte[]> chunks = new ArrayList<>();
  private final IntArray chunkOf = new IntArray();
  private final IntArray offsetOf = new IntArray();
  private final IntArray lengthOf = new IntArray();
  private int used;

  /**
   * Adds a string.
   *
   * @param s the string
   * @return its number
   */
  int add(String s) {
    return add(utf8(s));
  }

  /**
   * Adds a string given as UTF-8.
   *
   * @param bytes the UTF-8 bytes
   * @return its number
   */
  int add(byte[] bytes) {
    if (bytes.length > CHUNK) {
      chunks.add(bytes.clone());
      chunkOf.add(chunks.size() - 1);
      offsetOf.add(0);
      used = CHUNK; // the next small string starts a new chunk
    } else {
      if (chunks.isEmpty() || used + bytes.length > CHUNK) {
        chunks.add(new byte[CHUNK]);
        used = 0;
      }
      byte[] chunk = chunks.get(chunks.size() - 1);
      System.arraycopy(bytes, 0, chunk, used, bytes.length);
      chunkOf.add(chunks.size() - 1);
      offsetOf.add(used);
      used += bytes.length;
    }
    lengthOf.add(bytes.length);
    return lengthOf.size() - 1;
  }

  /**
   * A string.
   *
   * @param index its number
   * @return the string
   */
  String get(int index) {
    return new String(
        chunks.get(chunkOf.get(index)),
        offsetOf.get(index),
        lengthOf.get(index),
        StandardCharsets.UTF_8);
  }

  /**
   * Whether a stored string equals the given UTF-8 bytes.
   *
   * @param index its number
   * @param bytes the UTF-8 bytes
   * @return {@code true} if equal
   */
  boolean equalsAt(int index, byte[] bytes) {
    int offset = offsetOf.get(index);
    int length = lengthOf.get(index);
    return length == bytes.length
        && Arrays.equals(chunks.get(chunkOf.get(index)), offset, offset + length, bytes, 0, length);
  }

  /**
   * How many strings are stored.
   *
   * @return the count
   */
  int size() {
    return lengthOf.size();
  }

  static byte[] utf8(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }
}
