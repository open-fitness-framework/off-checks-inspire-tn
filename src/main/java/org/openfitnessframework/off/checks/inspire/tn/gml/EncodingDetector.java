package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Determines the encoding of an XML file from its byte order mark and XML declaration (XML 1.0,
 * appendix F): byte order mark first, then the declared encoding, otherwise UTF-8.
 */
final class EncodingDetector {

  /** How many bytes are looked at to find the XML declaration. */
  static final int HEAD = 1024;

  /**
   * The encoding of a file.
   *
   * @param charset the charset to decode with
   * @param bomLength the number of byte order mark bytes to skip
   */
  record Detected(Charset charset, int bomLength) {}

  private static final Pattern ENCODING =
      Pattern.compile("[ \\t\\r\\n]encoding[ \\t\\r\\n]*=[ \\t\\r\\n]*(?:\"([^\"]*)\"|'([^']*)')");

  private static final Charset UTF_32BE = Charset.forName("UTF-32BE");
  private static final Charset UTF_32LE = Charset.forName("UTF-32LE");

  private EncodingDetector() {}

  /**
   * Determines the encoding.
   *
   * @param head the first bytes of the file
   * @param length how many of them are valid
   * @return the encoding, or {@code null} for an unsupported or contradicting encoding
   */
  static @Nullable Detected detect(byte[] head, int length) {
    Charset family;
    int bom = 0;
    boolean hasBom = true;
    if (startsWith(head, length, 0x00, 0x00, 0xFE, 0xFF)) {
      family = UTF_32BE;
      bom = 4;
    } else if (startsWith(head, length, 0xFF, 0xFE, 0x00, 0x00)) {
      family = UTF_32LE;
      bom = 4;
    } else if (startsWith(head, length, 0xEF, 0xBB, 0xBF)) {
      family = StandardCharsets.UTF_8;
      bom = 3;
    } else if (startsWith(head, length, 0xFE, 0xFF)) {
      family = StandardCharsets.UTF_16BE;
      bom = 2;
    } else if (startsWith(head, length, 0xFF, 0xFE)) {
      family = StandardCharsets.UTF_16LE;
      bom = 2;
    } else {
      hasBom = false;
      if (startsWith(head, length, 0x00, 0x00, 0x00, 0x3C)) {
        family = UTF_32BE;
      } else if (startsWith(head, length, 0x3C, 0x00, 0x00, 0x00)) {
        family = UTF_32LE;
      } else if (startsWith(head, length, 0x00, 0x3C, 0x00, 0x3F)) {
        family = StandardCharsets.UTF_16BE;
      } else if (startsWith(head, length, 0x3C, 0x00, 0x3F, 0x00)) {
        family = StandardCharsets.UTF_16LE;
      } else {
        family = StandardCharsets.ISO_8859_1;
      }
    }
    String declared = declaredEncoding(head, bom, length, family);
    if (declared == null) {
      return new Detected(
          family.equals(StandardCharsets.ISO_8859_1) ? StandardCharsets.UTF_8 : family, bom);
    }
    Charset charset = lookup(declared);
    if (charset == null) {
      return null;
    }
    if (family.equals(StandardCharsets.ISO_8859_1)) {
      return isWide(charset) ? null : new Detected(charset, 0);
    }
    if (family.equals(StandardCharsets.UTF_8)) {
      return charset.equals(StandardCharsets.UTF_8) ? new Detected(family, bom) : null;
    }
    return compatible(family, charset, hasBom) ? new Detected(family, bom) : null;
  }

  private static boolean compatible(Charset family, Charset declared, boolean hasBom) {
    String name = declared.name();
    if (family.equals(StandardCharsets.UTF_16BE) || family.equals(StandardCharsets.UTF_16LE)) {
      return name.equals("UTF-16") || declared.equals(family) || (!hasBom && isUtf16(declared));
    }
    return name.equals("UTF-32") || declared.equals(family) || (!hasBom && isUtf32(declared));
  }

  private static boolean isUtf16(Charset c) {
    return Set.of("UTF-16", "UTF-16BE", "UTF-16LE").contains(c.name());
  }

  private static boolean isUtf32(Charset c) {
    return Set.of("UTF-32", "UTF-32BE", "UTF-32LE").contains(c.name());
  }

  private static boolean isWide(Charset c) {
    return isUtf16(c) || isUtf32(c);
  }

  private static @Nullable Charset lookup(String name) {
    try {
      return Charset.forName(name);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static @Nullable String declaredEncoding(
      byte[] head, int offset, int length, Charset family) {
    String text;
    try {
      text =
          family
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPLACE)
              .onUnmappableCharacter(CodingErrorAction.REPLACE)
              .decode(ByteBuffer.wrap(head, offset, length - offset))
              .toString();
    } catch (CharacterCodingException e) {
      return null; // not reached with REPLACE
    }
    if (!text.startsWith("<?xml") || text.length() < 6 || !Xml.isWhitespace(text.charAt(5))) {
      return null;
    }
    int end = text.indexOf("?>");
    String declaration = end >= 0 ? text.substring(0, end) : text;
    Matcher m = ENCODING.matcher(declaration);
    if (!m.find()) {
      return null;
    }
    String value = m.group(1) != null ? m.group(1) : m.group(2);
    return value == null ? "" : value;
  }

  private static boolean startsWith(byte[] head, int length, int... prefix) {
    if (length < prefix.length) {
      return false;
    }
    for (int i = 0; i < prefix.length; i++) {
      if ((head[i] & 0xFF) != prefix[i]) {
        return false;
      }
    }
    return true;
  }
}
