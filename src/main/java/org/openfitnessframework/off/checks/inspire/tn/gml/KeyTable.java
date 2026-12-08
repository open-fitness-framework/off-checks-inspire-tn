package org.openfitnessframework.off.checks.inspire.tn.gml;

/**
 * A compact set of 128-bit keys, each with an object number and an info word: entries in paged
 * columns in insertion order, found through an open-addressing table of entry numbers with linear
 * probing. The table grows by half when it is three quarters full and is held in pages, so that
 * nothing large is contiguous; the entries never move.
 *
 * <p>Use: {@link #probe} a key, then {@link #entry()} if it is there, or {@link #insert} it.
 */
final class KeyTable {

  private static final int PAGE_BITS = 16;
  private static final int PAGE = 1 << PAGE_BITS;
  private static final int MASK = PAGE - 1;

  private final LongArray high = new LongArray();
  private final LongArray low = new LongArray();
  private final IntArray object = new IntArray();
  private final IntArray info = new IntArray();
  private int[][] slots = new int[0][];
  private int capacity;
  private int slot;

  /**
   * Looks for a key and remembers its slot.
   *
   * @param h the first 64 bits
   * @param l the last 64 bits
   * @return {@code true} if the key is in the table
   */
  boolean probe(long h, long l) {
    if (capacity == 0) {
      slot = -1;
      return false;
    }
    int s = start(l, capacity);
    while (true) {
      int e = slots[s >>> PAGE_BITS][s & MASK] - 1;
      if (e < 0) {
        slot = s;
        return false;
      }
      if (low.get(e) == l && high.get(e) == h) {
        slot = s;
        return true;
      }
      s = s + 1 == capacity ? 0 : s + 1;
    }
  }

  /**
   * The entry found by the last successful {@link #probe}.
   *
   * @return the entry number
   */
  int entry() {
    return slots[slot >>> PAGE_BITS][slot & MASK] - 1;
  }

  /**
   * Inserts the key the last {@link #probe} did not find.
   *
   * @param h the first 64 bits
   * @param l the last 64 bits
   * @param objectNumber the object number
   * @param infoWord the info word
   * @return the new entry number
   */
  int insert(long h, long l, int objectNumber, int infoWord) {
    int e = high.size();
    high.add(h);
    low.add(l);
    object.add(objectNumber);
    info.add(infoWord);
    if (capacity == 0 || (long) (e + 1) * 4 > (long) capacity * 3) {
      grow();
    } else {
      slots[slot >>> PAGE_BITS][slot & MASK] = e + 1;
    }
    return e;
  }

  int object(int entry) {
    return object.get(entry);
  }

  int info(int entry) {
    return info.get(entry);
  }

  void info(int entry, int value) {
    info.set(entry, value);
  }

  int size() {
    return high.size();
  }

  /** The first slot of a key: the top bits of a multiplication, so any capacity works. */
  private static int start(long l, int capacity) {
    return (int) (((l >>> 32) * capacity) >>> 32);
  }

  /** Builds a table 1.5 times as large (at least one page) and puts every entry into it. */
  private void grow() {
    int pages = Math.max(1, (int) (((long) capacity * 3 / 2 + MASK) >>> PAGE_BITS));
    if ((long) pages * PAGE > Integer.MAX_VALUE / 2) {
      throw new IllegalStateException("the index is too large");
    }
    int[][] table = new int[pages][];
    slots = new int[0][];
    for (int i = 0; i < pages; i++) {
      table[i] = new int[PAGE];
    }
    int size = pages * PAGE;
    for (int e = 0; e < high.size(); e++) {
      int s = start(low.get(e), size);
      while (table[s >>> PAGE_BITS][s & MASK] != 0) {
        s = s + 1 == size ? 0 : s + 1;
      }
      table[s >>> PAGE_BITS][s & MASK] = e + 1;
    }
    slots = table;
    capacity = size;
  }
}
