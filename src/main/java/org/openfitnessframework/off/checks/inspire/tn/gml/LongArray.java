package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A growable array of longs in pages of 32 Ki values (256 KiB), so that large indexes neither copy
 * when they grow nor need huge contiguous arrays.
 */
final class LongArray {

  private static final int PAGE_BITS = 15;
  private static final int PAGE = 1 << PAGE_BITS;
  private static final int MASK = PAGE - 1;

  private final List<long[]> pages = new ArrayList<>();
  private int size;

  void add(long value) {
    int page = size >>> PAGE_BITS;
    int slot = size & MASK;
    if (page == pages.size()) {
      pages.add(new long[page == 0 ? 16 : PAGE]);
    } else if (page == 0 && slot == pages.get(0).length) {
      pages.set(0, Arrays.copyOf(pages.get(0), Math.min(PAGE, slot * 2)));
    }
    pages.get(page)[slot] = value;
    size++;
  }

  long get(int index) {
    if (index >= size || index < 0) {
      throw new IndexOutOfBoundsException(index);
    }
    return pages.get(index >>> PAGE_BITS)[index & MASK];
  }

  int size() {
    return size;
  }
}
