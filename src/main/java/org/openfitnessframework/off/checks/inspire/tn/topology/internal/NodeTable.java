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
 * The points of the nodes of one run, in compact columns: per node its two coordinates, the {@code
 * srsName} (interned), a problem, and the position as written (bytes; it holds only {@code
 * xs:double} literals, spaces and the mask). A node that was never read has {@link
 * GeometryProblem#MISSING}.
 */
final class NodeTable {

  private final int[] slotOf;
  private final double[] first;
  private final double[] second;
  private final int[] srs;
  private final @Nullable GeometryProblem[] problem;
  private final int[] textStart;
  private final int[] textEnd;
  private byte[] text = new byte[1024];
  private int textSize;
  private final List<String> srsNames = new ArrayList<>();
  private final Map<String, Integer> srsNumbers = new HashMap<>();

  /**
   * A table for the given node objects.
   *
   * @param objects the number of objects of the snapshot
   * @param nodes the indexes of the node objects
   */
  NodeTable(int objects, int[] nodes) {
    slotOf = new int[objects];
    Arrays.fill(slotOf, -1);
    for (int i = 0; i < nodes.length; i++) {
      slotOf[nodes[i]] = i;
    }
    first = new double[nodes.length];
    second = new double[nodes.length];
    srs = new int[nodes.length];
    problem = new GeometryProblem[nodes.length];
    Arrays.fill(problem, GeometryProblem.MISSING);
    textStart = new int[nodes.length];
    textEnd = new int[nodes.length];
  }

  /**
   * Whether an object is a node.
   *
   * @param object the object index
   * @return {@code true} for a node
   */
  boolean isNode(int object) {
    return object >= 0 && object < slotOf.length && slotOf[object] >= 0;
  }

  /**
   * Records the point of a node.
   *
   * @param object the node's object index
   * @param point what was read
   */
  void put(int object, EndPoints point) {
    int slot = slotOf[object];
    if (slot < 0) {
      return;
    }
    GeometryProblem p = point.problem();
    GmlPosition position = point.first();
    if (p != null || position == null) {
      problem[slot] = p == null ? GeometryProblem.MISSING : p;
      return;
    }
    problem[slot] = null;
    first[slot] = position.first();
    second[slot] = position.second();
    srs[slot] = srsNumbers.computeIfAbsent(position.srsName(), this::addSrs);
    byte[] bytes = position.written().getBytes(StandardCharsets.UTF_8);
    if (textSize + bytes.length > text.length) {
      text = Arrays.copyOf(text, Math.max(text.length * 2, textSize + bytes.length));
    }
    System.arraycopy(bytes, 0, text, textSize, bytes.length);
    textStart[slot] = textSize;
    textSize += bytes.length;
    textEnd[slot] = textSize;
  }

  private int addSrs(String name) {
    srsNames.add(name);
    return srsNames.size() - 1;
  }

  /**
   * Why a node's point could not be read.
   *
   * @param object the node's object index
   * @return the problem, or {@code null} if it was read
   */
  @Nullable GeometryProblem problem(int object) {
    return problem[slotOf[object]];
  }

  /**
   * The point of a node that was read.
   *
   * @param object the node's object index
   * @return the position
   */
  GmlPosition position(int object) {
    int slot = slotOf[object];
    return new GmlPosition(
        first[slot],
        second[slot],
        new String(text, textStart[slot], textEnd[slot] - textStart[slot], StandardCharsets.UTF_8),
        srsNames.get(srs[slot]));
  }

  /**
   * The {@code srsName} of a node that was read.
   *
   * @param object the node's object index
   * @return the {@code srsName}
   */
  String srsName(int object) {
    return srsNames.get(srs[slotOf[object]]);
  }

  /**
   * The first coordinate of a node that was read.
   *
   * @param object the node's object index
   * @return the coordinate
   */
  double first(int object) {
    return first[slotOf[object]];
  }

  /**
   * The second coordinate of a node that was read.
   *
   * @param object the node's object index
   * @return the coordinate
   */
  double second(int object) {
    return second[slotOf[object]];
  }
}
