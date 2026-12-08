package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.EndPoints;
import org.openfitnessframework.off.checks.inspire.tn.gml.GeometryProblem;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlPosition;

/**
 * The points of the nodes of one run, filled in the first reading pass, in compact paged columns:
 * per node its object number, two coordinates, the {@code srsName} (interned), a problem, and the
 * position as written (bytes; it holds only {@code xs:double} literals, spaces and the mask). Nodes
 * are found by object number; an object that is not in the table is not a node.
 */
final class NodeTable {

  private static final int PAGE_BITS = 13;
  private static final int PAGE = 1 << PAGE_BITS;
  private static final int MASK = PAGE - 1;
  private static final int TEXT_CHUNK = 1 << 18;
  private static final byte READ = -1;
  private static final List<GeometryProblem> PROBLEMS = List.of(GeometryProblem.values());

  private final List<int[]> objects = new ArrayList<>();
  private final List<double[]> first = new ArrayList<>();
  private final List<double[]> second = new ArrayList<>();
  private final List<int[]> srs = new ArrayList<>();
  private final List<byte[]> problem = new ArrayList<>();
  private final List<long[]> text = new ArrayList<>();
  private final List<byte[]> chunks = new ArrayList<>();
  private int chunkUsed = TEXT_CHUNK;
  private final List<String> srsNames = new ArrayList<>();
  private final Map<String, Integer> srsNumbers = new HashMap<>();
  private int size;
  private boolean ascending = true;
  private int last = -1;
  private int @Nullable [] order;
  private int cachedObject = -1;
  private int cachedSlot = -1;

  /**
   * Records the point of a node.
   *
   * @param object the node's object number
   * @param point what was read
   */
  void put(int object, EndPoints point) {
    int page = size >>> PAGE_BITS;
    int at = size & MASK;
    if (at == 0) {
      objects.add(new int[PAGE]);
      first.add(new double[PAGE]);
      second.add(new double[PAGE]);
      srs.add(new int[PAGE]);
      problem.add(new byte[PAGE]);
      text.add(new long[PAGE]);
    }
    if (object <= last) {
      ascending = false;
    }
    last = Math.max(last, object);
    objects.get(page)[at] = object;
    size++;
    GeometryProblem p = point.problem();
    GmlPosition position = point.first();
    if (p != null || position == null) {
      problem.get(page)[at] = (byte) PROBLEMS.indexOf(p == null ? GeometryProblem.MISSING : p);
      return;
    }
    problem.get(page)[at] = READ;
    first.get(page)[at] = position.first();
    second.get(page)[at] = position.second();
    srs.get(page)[at] = srsNumbers.computeIfAbsent(position.srsName(), this::addSrs);
    text.get(page)[at] = store(position.written().getBytes(StandardCharsets.UTF_8));
  }

  /** Stores bytes in a chunk; returns the chunk, offset and length packed into a long. */
  private long store(byte[] bytes) {
    if (bytes.length > TEXT_CHUNK - chunkUsed) {
      chunks.add(new byte[Math.max(TEXT_CHUNK, bytes.length)]);
      chunkUsed = 0;
    }
    System.arraycopy(bytes, 0, chunks.get(chunks.size() - 1), chunkUsed, bytes.length);
    long packed = ((long) (chunks.size() - 1) << 40) | ((long) chunkUsed << 20) | bytes.length;
    chunkUsed += bytes.length;
    return packed;
  }

  private int addSrs(String name) {
    srsNames.add(name);
    return srsNames.size() - 1;
  }

  /** Ends filling: the table is searched by object number from now on. */
  void seal() {
    if (ascending) {
      order = null;
      return;
    }
    long[] keys = new long[size];
    for (int i = 0; i < size; i++) {
      keys[i] = ((long) objectAt(i) << 32) | i;
    }
    Arrays.sort(keys);
    int[] sorted = new int[size];
    for (int i = 0; i < size; i++) {
      sorted[i] = (int) keys[i];
    }
    order = sorted;
  }

  private int objectAt(int slot) {
    return objects.get(slot >>> PAGE_BITS)[slot & MASK];
  }

  private int sortedSlot(int i) {
    int[] o = order;
    return o == null ? i : o[i];
  }

  /** The slot of a node, or -1. */
  private int slot(int object) {
    if (object == cachedObject) {
      return cachedSlot;
    }
    int low = 0;
    int high = size - 1;
    int found = -1;
    while (low <= high) {
      int mid = (low + high) >>> 1;
      int o = objectAt(sortedSlot(mid));
      if (o == object) {
        found = sortedSlot(mid);
        break;
      }
      if (o < object) {
        low = mid + 1;
      } else {
        high = mid - 1;
      }
    }
    cachedObject = object;
    cachedSlot = found;
    return found;
  }

  private int known(int object) {
    int s = slot(object);
    if (s < 0) {
      throw new IllegalArgumentException("not a node");
    }
    return s;
  }

  /**
   * Whether an object is a node.
   *
   * @param object the object number
   * @return {@code true} for a node
   */
  boolean isNode(int object) {
    return object >= 0 && slot(object) >= 0;
  }

  /**
   * Why a node's point could not be read.
   *
   * @param object the node's object number
   * @return the problem, or {@code null} if it was read
   */
  @Nullable GeometryProblem problem(int object) {
    int s = known(object);
    byte p = problem.get(s >>> PAGE_BITS)[s & MASK];
    return p == READ ? null : PROBLEMS.get(p);
  }

  /**
   * The point of a node that was read.
   *
   * @param object the node's object number
   * @return the position
   */
  GmlPosition position(int object) {
    int s = known(object);
    long packed = text.get(s >>> PAGE_BITS)[s & MASK];
    byte[] chunk = chunks.get((int) (packed >>> 40));
    String written =
        new String(
            chunk,
            (int) ((packed >>> 20) & 0xfffff),
            (int) (packed & 0xfffff),
            StandardCharsets.UTF_8);
    return new GmlPosition(first(object), second(object), written, srsName(object));
  }

  /**
   * The {@code srsName} of a node that was read.
   *
   * @param object the node's object number
   * @return the {@code srsName}
   */
  String srsName(int object) {
    int s = known(object);
    return srsNames.get(srs.get(s >>> PAGE_BITS)[s & MASK]);
  }

  /**
   * The first coordinate of a node that was read.
   *
   * @param object the node's object number
   * @return the coordinate
   */
  double first(int object) {
    int s = known(object);
    return first.get(s >>> PAGE_BITS)[s & MASK];
  }

  /**
   * The second coordinate of a node that was read.
   *
   * @param object the node's object number
   * @return the coordinate
   */
  double second(int object) {
    int s = known(object);
    return second.get(s >>> PAGE_BITS)[s & MASK];
  }
}
