package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The 128-bit key of an id or an identifier value in the lean index: the first 128 bits of the
 * SHA-256 digest of its exact UTF-8 bytes. A collision-resistant hash, so that a snapshot cannot be
 * made to match two different values on purpose; by chance two values match with a probability
 * below 10⁻²⁰ up to 100 million values. The two halves are read after {@link #hash(String)}.
 *
 * <p>An instance keeps the last result; it is used by one thread at a time.
 */
final class Hash128 {

  private final MessageDigest sha256;
  private long high;
  private long low;

  Hash128() {
    try {
      sha256 = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java platform has SHA-256", e);
    }
  }

  /**
   * Hashes a string.
   *
   * @param s the string
   * @return this, with the result
   */
  Hash128 hash(String s) {
    return hash(s.getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Hashes bytes.
   *
   * @param data the bytes
   * @return this, with the result
   */
  Hash128 hash(byte[] data) {
    byte[] digest = sha256.digest(data);
    high = bigEndian(digest, 0);
    low = bigEndian(digest, 8);
    return this;
  }

  /**
   * The first 64 bits of the last result.
   *
   * @return the bits
   */
  long high() {
    return high;
  }

  /**
   * The last 64 bits of the last result.
   *
   * @return the bits
   */
  long low() {
    return low;
  }

  /** The finalisation mix of MurmurHash3: a bijection on 64 bits that spreads every bit. */
  static long mix(long value) {
    long k = value;
    k ^= k >>> 33;
    k *= 0xff51afd7ed558ccdL;
    k ^= k >>> 33;
    k *= 0xc4ceb9fe1a85ec53L;
    k ^= k >>> 33;
    return k;
  }

  private static long bigEndian(byte[] b, int at) {
    long v = 0;
    for (int i = 0; i < 8; i++) {
      v = (v << 8) | (b[at + i] & 0xffL);
    }
    return v;
  }
}
