package org.openfitnessframework.off.checks.inspire.tn.evidence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.ElementPath;

/**
 * The grouped findings of a run. Identical findings (same constraint, same masked message) form one
 * group; groups are kept in the order of their first occurrence. At most {@code maxGroups} groups
 * and {@code maxOccurrences} occurrences per group are kept; everything beyond is only counted:
 * distinct further groups in {@link #groupsOmitted()}, further occurrences in their group's count.
 * Memory stays bounded: an omitted group costs one 64-bit hash.
 */
public final class Findings {

  /**
   * One listed occurrence.
   *
   * @param file the snapshot-relative path
   * @param line the 1-based line, or 0 if unknown
   * @param column the 1-based column, or 0 if unknown
   * @param path the path, or {@code null} if unknown
   * @param target the referenced target as it may appear in the evidence, or {@code null} if the
   *     check reports none
   */
  public record Occurrence(
      String file, int line, int column, @Nullable ElementPath path, @Nullable String target) {}

  /** One group. */
  public static final class Group {
    private final String code;
    private final String message;
    private long count;
    private int files;
    private int lastFile = -1;
    private final List<Occurrence> occurrences = new ArrayList<>();

    Group(String code, String message) {
      this.code = code;
      this.message = message;
    }

    /**
     * The code: a check's own code, a reading-problem code or a validator constraint.
     *
     * @return the code
     */
    public String code() {
      return code;
    }

    /**
     * The masked message.
     *
     * @return the message
     */
    public String message() {
      return message;
    }

    /**
     * The exact number of occurrences.
     *
     * @return the count
     */
    public long count() {
      return count;
    }

    /**
     * The number of files the group occurs in.
     *
     * @return the count
     */
    public int files() {
      return files;
    }

    /**
     * The listed occurrences, at most the cap.
     *
     * @return the occurrences
     */
    public List<Occurrence> occurrences() {
      return occurrences;
    }
  }

  /** Builds the path of an occurrence only if it is listed. */
  public interface PathSource {
    /**
     * The path.
     *
     * @return the path, or {@code null} if unknown
     */
    @Nullable ElementPath path();
  }

  private final int maxGroups;
  private final int maxOccurrences;
  private final Map<String, Group> groups = new LinkedHashMap<>();
  private final LongSet omitted = new LongSet();
  private boolean truncated;

  /**
   * Empty findings.
   *
   * @param maxGroups the most groups listed
   * @param maxOccurrences the most occurrences listed per group
   */
  public Findings(int maxGroups, int maxOccurrences) {
    this.maxGroups = maxGroups;
    this.maxOccurrences = maxOccurrences;
  }

  /**
   * Adds one occurrence.
   *
   * @param code the code (a check's own code, a reading-problem code or a constraint)
   * @param message the masked message
   * @param fileIndex the number of the file in reading order
   * @param file the snapshot-relative path
   * @param line the line, or 0
   * @param column the column, or 0
   * @param path builds the path if the occurrence is listed
   */
  public void add(
      String code,
      String message,
      int fileIndex,
      String file,
      int line,
      int column,
      PathSource path) {
    add(code, message, fileIndex, file, line, column, path, null);
  }

  /**
   * Adds one occurrence with its target.
   *
   * @param code the code (a check's own code, a reading-problem code or a constraint)
   * @param message the masked message
   * @param fileIndex the number of the file in reading order
   * @param file the snapshot-relative path
   * @param line the line, or 0
   * @param column the column, or 0
   * @param path builds the path if the occurrence is listed
   * @param target the target as it may appear in the evidence, or {@code null}
   * @return whether the occurrence is listed (not only counted)
   */
  public boolean add(
      String code,
      String message,
      int fileIndex,
      String file,
      int line,
      int column,
      PathSource path,
      @Nullable String target) {
    String key = code + '\u0000' + message;
    Group group = groups.get(key);
    if (group == null) {
      if (groups.size() >= maxGroups) {
        omitted.add(hash(key));
        truncated = true;
        return false;
      }
      group = new Group(code, message);
      groups.put(key, group);
    }
    group.count++;
    if (group.lastFile != fileIndex) {
      group.lastFile = fileIndex;
      group.files++;
    }
    if (group.occurrences.size() < maxOccurrences) {
      group.occurrences.add(new Occurrence(file, line, column, path.path(), target));
      return true;
    }
    truncated = true;
    return false;
  }

  /**
   * The listed groups, in order of first occurrence.
   *
   * @return the groups
   */
  public Collection<Group> groups() {
    return groups.values();
  }

  /**
   * The number of distinct groups beyond {@code maxGroups}.
   *
   * @return the count
   */
  public long groupsOmitted() {
    return omitted.size();
  }

  /**
   * Whether a group or an occurrence was left out.
   *
   * @return {@code true} if anything was left out
   */
  public boolean truncated() {
    return truncated;
  }

  /** FNV-1a, 64 bits, over the UTF-16 code units. */
  static long hash(String s) {
    long h = 0xcbf29ce484222325L;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      h ^= c & 0xFF;
      h *= 0x100000001b3L;
      h ^= c >>> 8;
      h *= 0x100000001b3L;
    }
    return h;
  }

  /** A set of longs with open addressing; 0 is stored separately. */
  static final class LongSet {
    private long[] table = new long[16];
    private int size;
    private boolean zero;

    void add(long value) {
      if (value == 0) {
        zero = true;
        return;
      }
      if ((size + 1) * 2 > table.length) {
        grow();
      }
      if (insert(table, value)) {
        size++;
      }
    }

    long size() {
      return size + (zero ? 1L : 0L);
    }

    private static boolean insert(long[] table, long value) {
      int mask = table.length - 1;
      int i = (int) (value ^ (value >>> 32)) & mask;
      while (table[i] != 0) {
        if (table[i] == value) {
          return false;
        }
        i = (i + 1) & mask;
      }
      table[i] = value;
      return true;
    }

    private void grow() {
      long[] bigger = new long[table.length * 2];
      for (long v : table) {
        if (v != 0) {
          insert(bigger, v);
        }
      }
      table = bigger;
    }
  }
}
