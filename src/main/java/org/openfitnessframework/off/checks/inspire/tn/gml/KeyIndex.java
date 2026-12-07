package org.openfitnessframework.off.checks.inspire.tn.gml;

/**
 * A compact index from string keys to chains of entry numbers in insertion order. The keys live in
 * a {@link StringStore} under the entry numbers; the index adds an open-addressing table of
 * distinct keys and one "next entry with the same key" number per entry.
 */
final class KeyIndex {

  private final StringStore keys;
  private final IntArray first = new IntArray();
  private final IntArray last = new IntArray();
  private final IntArray hashes = new IntArray();
  private final IntArray next = new IntArray();
  private int[] table = new int[64];

  /**
   * An index over keys stored elsewhere.
   *
   * @param keys the key of every entry, under the entry's number
   */
  KeyIndex(StringStore keys) {
    this.keys = keys;
  }

  /**
   * Adds an entry, whose key is already in the store, to the chain of its key. Entries are added in
   * increasing order; numbers may be skipped.
   *
   * @param key the key
   * @param entry the entry number
   * @return the number of the distinct key; a new key gets the next number
   */
  int add(String key, int entry) {
    while (next.size() <= entry) {
      next.add(-1);
    }
    byte[] bytes = StringStore.utf8(key);
    int hash = key.hashCode();
    int slot = slot(bytes, hash);
    int distinct = table[slot] - 1;
    if (distinct < 0) {
      distinct = first.size();
      first.add(entry);
      last.add(entry);
      hashes.add(hash);
      table[slot] = distinct + 1;
      if (first.size() * 2 > table.length) {
        grow();
      }
    } else {
      next.set(last.get(distinct), entry);
      last.set(distinct, entry);
    }
    return distinct;
  }

  /**
   * The distinct key number of a key.
   *
   * @param key the key
   * @return the number, or -1 if the key was never added
   */
  int find(String key) {
    return table[slot(StringStore.utf8(key), key.hashCode())] - 1;
  }

  /**
   * The first entry of a distinct key.
   *
   * @param distinct the distinct key number
   * @return the entry
   */
  int first(int distinct) {
    return first.get(distinct);
  }

  /**
   * The next entry with the same key.
   *
   * @param entry an entry
   * @return the next entry, or -1
   */
  int next(int entry) {
    return next.get(entry);
  }

  private int slot(byte[] key, int hash) {
    int mask = table.length - 1;
    int slot = spread(hash) & mask;
    while (true) {
      int distinct = table[slot] - 1;
      if (distinct < 0
          || (hashes.get(distinct) == hash && keys.equalsAt(first.get(distinct), key))) {
        return slot;
      }
      slot = (slot + 1) & mask;
    }
  }

  private static int spread(int h) {
    return h ^ (h >>> 16);
  }

  private void grow() {
    table = new int[table.length * 2];
    int mask = table.length - 1;
    for (int d = 0; d < first.size(); d++) {
      int slot = spread(hashes.get(d)) & mask;
      while (table[slot] != 0) {
        slot = (slot + 1) & mask;
      }
      table[slot] = d + 1;
    }
  }
}
