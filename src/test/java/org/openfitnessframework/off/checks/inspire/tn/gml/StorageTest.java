package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The compact storage behind the lean index. */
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
  void longArrayGrowsInPages() {
    LongArray a = new LongArray();
    int n = 3 * 32_768 + 7;
    for (int i = 0; i < n; i++) {
      a.add((i * 3L) << 32);
    }
    assertThat(a.size()).isEqualTo(n);
    assertThat(a.get(0)).isZero();
    assertThat(a.get(32_767)).isEqualTo((32_767 * 3L) << 32);
    assertThat(a.get(n - 1)).isEqualTo(((n - 1) * 3L) << 32);
    assertThatThrownBy(() -> a.get(n)).isInstanceOf(IndexOutOfBoundsException.class);
    assertThatThrownBy(() -> a.get(-1)).isInstanceOf(IndexOutOfBoundsException.class);
  }

  @Test
  void hash128IsTheFirstHalfOfSha256OfTheUtf8Bytes() {
    Hash128 h = new Hash128();
    h.hash("");
    assertThat(h.high()).isEqualTo(0xe3b0c44298fc1c14L);
    assertThat(h.low()).isEqualTo(0x9afbf4c8996fb924L);
    h.hash("abc");
    assertThat(h.high()).isEqualTo(0xba7816bf8f01cfeaL);
    assertThat(h.low()).isEqualTo(0x414140de5dae2223L);
    // every tail length gives a different key, and the bytes are UTF-8
    java.util.Set<String> keys = new java.util.HashSet<>();
    for (int i = 0; i <= 40; i++) {
      h.hash("x".repeat(i));
      keys.add(h.high() + "/" + h.low());
    }
    assertThat(keys).hasSize(41);
    h.hash("Straße");
    long high = h.high();
    h.hash("Straße".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    assertThat(h.high()).isEqualTo(high);
    h.hash("Strasse");
    assertThat(h.high()).isNotEqualTo(high);
  }

  @Test
  void keyTableFindsInsertsAndGrows() {
    KeyTable table = new KeyTable();
    assertThat(table.probe(1, 2)).isFalse();
    int n = 200_000;
    for (int i = 0; i < n; i++) {
      long l = Hash128.mix(i);
      assertThat(table.probe(i, l)).isFalse();
      assertThat(table.insert(i, l, i * 2, i)).isEqualTo(i);
    }
    assertThat(table.size()).isEqualTo(n);
    for (int i = 0; i < n; i += 997) {
      assertThat(table.probe(i, Hash128.mix(i))).isTrue();
      int e = table.entry();
      assertThat(table.object(e)).isEqualTo(i * 2);
      assertThat(table.info(e)).isEqualTo(i);
      table.info(e, -i);
      assertThat(table.info(e)).isEqualTo(-i);
    }
    // the same low bits with another high half is another key
    assertThat(table.probe(-5, Hash128.mix(5))).isFalse();
    // keys that start in the same slot are probed past each other, also across the end
    KeyTable same = new KeyTable();
    for (int i = 0; i < 10; i++) {
      assertThat(same.probe(i, -1L)).isFalse();
      same.insert(i, -1L, i, 0);
    }
    for (int i = 0; i < 10; i++) {
      assertThat(same.probe(i, -1L)).isTrue();
      assertThat(same.object(same.entry())).isEqualTo(i);
    }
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
