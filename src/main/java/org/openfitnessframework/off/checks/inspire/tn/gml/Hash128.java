package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.nio.charset.StandardCharsets;

/**
 * MurmurHash3 x64/128 (seed 0) of the exact UTF-8 bytes of a string: the key of an id or an
 * identifier value in the lean index. The two halves are read after {@link #hash(String)}.
 *
 * <p>An instance keeps the last result; it is used by one thread at a time.
 */
final class Hash128 {

  private static final long C1 = 0x87c37b91114253d5L;
  private static final long C2 = 0x4cf5ad432745937fL;

  private long high;
  private long low;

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
    int length = data.length;
    long h1 = 0;
    long h2 = 0;
    int blocks = length >>> 4;
    for (int i = 0; i < blocks; i++) {
      long k1 = littleEndian(data, i << 4);
      long k2 = littleEndian(data, (i << 4) + 8);
      k1 *= C1;
      k1 = Long.rotateLeft(k1, 31);
      k1 *= C2;
      h1 ^= k1;
      h1 = Long.rotateLeft(h1, 27);
      h1 += h2;
      h1 = h1 * 5 + 0x52dce729;
      k2 *= C2;
      k2 = Long.rotateLeft(k2, 33);
      k2 *= C1;
      h2 ^= k2;
      h2 = Long.rotateLeft(h2, 31);
      h2 += h1;
      h2 = h2 * 5 + 0x38495ab5;
    }
    int tail = blocks << 4;
    int rest = length & 15;
    long k1 = 0;
    long k2 = 0;
    for (int i = rest - 1; i >= 8; i--) {
      k2 ^= (data[tail + i] & 0xffL) << ((i - 8) * 8);
    }
    if (rest > 8) {
      k2 *= C2;
      k2 = Long.rotateLeft(k2, 33);
      k2 *= C1;
      h2 ^= k2;
    }
    for (int i = Math.min(rest, 8) - 1; i >= 0; i--) {
      k1 ^= (data[tail + i] & 0xffL) << (i * 8);
    }
    if (rest > 0) {
      k1 *= C1;
      k1 = Long.rotateLeft(k1, 31);
      k1 *= C2;
      h1 ^= k1;
    }
    h1 ^= length;
    h2 ^= length;
    h1 += h2;
    h2 += h1;
    h1 = mix(h1);
    h2 = mix(h2);
    h1 += h2;
    h2 += h1;
    high = h1;
    low = h2;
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

  /** The finalisation mix of MurmurHash3; a bijection on 64 bits. */
  static long mix(long value) {
    long k = value;
    k ^= k >>> 33;
    k *= 0xff51afd7ed558ccdL;
    k ^= k >>> 33;
    k *= 0xc4ceb9fe1a85ec53L;
    k ^= k >>> 33;
    return k;
  }

  private static long littleEndian(byte[] b, int at) {
    long v = 0;
    for (int i = 7; i >= 0; i--) {
      v = (v << 8) | (b[at + i] & 0xffL);
    }
    return v;
  }
}
