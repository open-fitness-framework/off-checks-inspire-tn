package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A growable array of ints in pages of 64 Ki values (256 KiB), so that large indexes neither copy
 * when they grow nor need huge contiguous arrays.
 */
final class IntArray {

  private static final int PAGE_BITS = 16;
  private static final int PAGE = 1 << PAGE_BITS;
  private static final int MASK = PAGE - 1;

  private final List<int[]> pages = new ArrayList<>();
  private int size;

  void add(int value) {
    int page = size >>> PAGE_BITS;
    int slot = size & MASK;
    if (page == pages.size()) {
      pages.add(new int[page == 0 ? 16 : PAGE]);
    } else if (page == 0 && slot == pages.get(0).length) {
      pages.set(0, Arrays.copyOf(pages.get(0), Math.min(PAGE, slot * 2)));
    }
    pages.get(page)[slot] = value;
    size++;
  }

  int get(int index) {
    if (index >= size || index < 0) {
      throw new IndexOutOfBoundsException(index);
    }
    return pages.get(index >>> PAGE_BITS)[index & MASK];
  }

  void set(int index, int value) {
    if (index >= size || index < 0) {
      throw new IndexOutOfBoundsException(index);
    }
    pages.get(index >>> PAGE_BITS)[index & MASK] = value;
  }

  int size() {
    return size;
  }
}
