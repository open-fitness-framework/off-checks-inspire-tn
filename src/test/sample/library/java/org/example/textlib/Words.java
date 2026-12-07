package org.example.textlib;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A tiny stand-in for a third-party library: splits text into words. The sample plug-in bundles it
 * relocated into its {@code .shaded} subpackage, as the real plug-in will bundle JTS.
 */
public final class Words {

  private Words() {}

  /**
   * Splits text into words: maximal runs of letters and digits, in lower case.
   *
   * @param text the text
   * @return the words in order of appearance
   */
  public static List<String> of(String text) {
    List<String> words = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      if (Character.isLetterOrDigit(cp)) {
        current.appendCodePoint(cp);
      } else if (current.length() > 0) {
        words.add(current.toString().toLowerCase(Locale.ROOT));
        current.setLength(0);
      }
      i += Character.charCount(cp);
    }
    if (current.length() > 0) {
      words.add(current.toString().toLowerCase(Locale.ROOT));
    }
    return words;
  }
}
