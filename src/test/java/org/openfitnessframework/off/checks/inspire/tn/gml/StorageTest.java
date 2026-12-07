package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The compact storage behind the index. */
class StorageTest {

  @Test
  void intArrayGrowsInPages() {
    IntArray a = new IntArray();
    int n = 3 * 65_536 + 7;
    for (int i = 0; i < n; i++) {
      a.add(i * 3);
    }
    assertThat(a.size()).isEqualTo(n);
    assertThat(a.get(0)).isZero();
    assertThat(a.get(65_535)).isEqualTo(65_535 * 3);
    assertThat(a.get(n - 1)).isEqualTo((n - 1) * 3);
    a.set(70_000, -1);
    assertThat(a.get(70_000)).isEqualTo(-1);
    assertThatThrownBy(() -> a.get(n)).isInstanceOf(IndexOutOfBoundsException.class);
    assertThatThrownBy(() -> a.get(-1)).isInstanceOf(IndexOutOfBoundsException.class);
    assertThatThrownBy(() -> a.set(n, 1)).isInstanceOf(IndexOutOfBoundsException.class);
    assertThatThrownBy(() -> a.set(-1, 1)).isInstanceOf(IndexOutOfBoundsException.class);
  }

  @Test
  void stringStoreKeepsSmallLargeAndNonAsciiStrings() {
    StringStore store = new StringStore();
    String large = "ä".repeat(300_000);
    assertThat(store.add("")).isZero();
    assertThat(store.add("Straße 😀")).isEqualTo(1);
    assertThat(store.add(large)).isEqualTo(2);
    for (int i = 0; i < 50_000; i++) {
      store.add("RoadLink_" + i);
    }
    assertThat(store.get(0)).isEmpty();
    assertThat(store.get(1)).isEqualTo("Straße 😀");
    assertThat(store.get(2).equals(large)).isTrue();
    assertThat(store.add("after")).isEqualTo(50_003);
    assertThat(store.get(50_003)).isEqualTo("after");
    assertThat(store.get(3 + 49_999)).isEqualTo("RoadLink_49999");
    assertThat(store.equalsAt(1, StringStore.utf8("Straße 😀"))).isTrue();
    assertThat(store.equalsAt(1, StringStore.utf8("Strasse"))).isFalse();
    assertThat(store.equalsAt(3, StringStore.utf8("RoadLink_1"))).isFalse();
    assertThat(store.size()).isEqualTo(50_004);
  }

  @Test
  void keyIndexChainsEntriesInOrderAndGrows() {
    StringStore keys = new StringStore();
    KeyIndex index = new KeyIndex(keys);
    for (int i = 0; i < 1000; i++) {
      String key = "k" + (i % 300);
      int entry = keys.add(key);
      index.add(key, entry);
    }
    // entries without key in the index are skipped
    keys.add("skipped");
    int last = keys.add("k5");
    index.add("k5", last);
    int distinct = index.find("k5");
    assertThat(distinct).isEqualTo(5);
    StringBuilder chain = new StringBuilder();
    for (int e = index.first(distinct); e >= 0; e = index.next(e)) {
      chain.append(e).append(' ');
    }
    assertThat(chain.toString()).isEqualTo("5 305 605 905 1001 ");
    assertThat(index.find("missing")).isEqualTo(-1);
    assertThat(index.find("skipped")).isEqualTo(-1);
  }

  @Test
  void keyIndexSeparatesKeysWithTheSameHash() {
    StringStore keys = new StringStore();
    KeyIndex index = new KeyIndex(keys);
    // "Aa" and "BB" have the same String hash code
    index.add("Aa", keys.add("Aa"));
    index.add("BB", keys.add("BB"));
    assertThat(index.find("Aa")).isZero();
    assertThat(index.find("BB")).isEqualTo(1);
  }

  @Test
  void problemsRefuseInconsistentComponents() {
    assertThatThrownBy(() -> ReadingProblem.of(ProblemCode.LIMIT_EXCEEDED, "f", 1, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ReadingProblem.of(ProblemCode.XML_NOT_WELL_FORMED, "f", -1, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ReadingProblem(
                ProblemCode.XML_NOT_WELL_FORMED, "f", 1, 1, Limit.NAME_LENGTH, null, 0, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            new ReadingProblem(ProblemCode.DUPLICATE_GML_ID, "f", 2, 3, null, "x", 0, 0).message())
        .isEqualTo("DUPLICATE_GML_ID in f at line 2, column 3: gml:id x");
    assertThat(ReadingProblem.of(ProblemCode.NOT_GML_32, "f", 0, 0).message())
        .isEqualTo("NOT_GML_32 in f");
  }

  @Test
  void xmlHelpers() {
    assertThat(Xml.trim(" \t\r\n ")).isEmpty();
    assertThat(Xml.trim(" x ")).isEqualTo(" x ");
    assertThat(Xml.isNcName("_̀")).isTrue();
    assertThat(Xml.isNcName("̀")).isFalse();
    assertThat(Xml.isNcName("a‿⁀")).isTrue();
    assertThat(Xml.isNcName("𐀀x")).isTrue();
    assertThat(Xml.isNcName("×")).isFalse();
    assertThat(Xml.isNcName("A;")).isFalse();
    for (int c :
        new int[] {
          0xC0, 0xD8, 0xF8, 0x370, 0x37F, 0x200C, 0x2070, 0x2C00, 0x3001, 0xF900, 0xFDF0, 0x10000
        }) {
      assertThat(Xml.isNcName(new String(Character.toChars(c))))
          .as(Integer.toHexString(c))
          .isTrue();
    }
    for (int c : new int[] {0xD7, 0xF7, 0x2000, 0x2190, 0x2FF0, 0xD800, 0xFDD0, 0xFFFE, 0xF0000}) {
      assertThat(Xml.isNcName("a" + new String(Character.toChars(c))))
          .as(Integer.toHexString(c))
          .isFalse();
    }
    assertThat(Xml.compareCodePoints("a", "ab")).isNegative();
    assertThat(Xml.compareCodePoints("😀", "Ａ")).isPositive();
    assertThat(Xml.compareCodePoints("x", "x")).isZero();
  }
}
