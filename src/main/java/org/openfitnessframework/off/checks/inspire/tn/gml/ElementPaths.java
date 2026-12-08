package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;

/**
 * Follows the open elements of one file and gives the {@link ElementPath} of the open element: the
 * steps from the nearest enclosing element with a valid {@code gml:id}, each with its sibling
 * counter. Fed with the start and end events of {@link HardenedXml}; one instance per file.
 */
public final class ElementPaths {

  /** The most distinct child names per element whose sibling positions are kept. */
  public static final int MAX_CHILD_NAMES = 10_000;

  /** An open element. */
  private static final class Frame {
    final String prefix;
    final String namespace;
    final String localName;
    final int index;
    final ElementPath.@Nullable Counter siblings;
    @Nullable String idPrefix;
    @Nullable String id;
    @Nullable Map<String, ElementPath.Counter> children;

    Frame(
        String prefix,
        String namespace,
        String localName,
        int index,
        ElementPath.@Nullable Counter siblings) {
      this.prefix = prefix;
      this.namespace = namespace;
      this.localName = localName;
      this.index = index;
      this.siblings = siblings;
    }

    ElementPath.Step step(boolean anchor) {
      return new ElementPath.Step(
          prefix,
          namespace,
          localName,
          index,
          siblings,
          anchor ? idPrefix : null,
          anchor ? id : null);
    }
  }

  private final List<Frame> open = new ArrayList<>();
  private @Nullable Frame root;

  /** A tracker before the root element. */
  public ElementPaths() {}

  /**
   * An element starts; call before looking at the element.
   *
   * @param x the reader, positioned on the start element
   */
  public void start(XMLStreamReader x) {
    String namespace = nonNull(x.getNamespaceURI());
    String prefix = nonNull(x.getPrefix());
    String local = x.getLocalName();
    Frame parent = open.isEmpty() ? null : open.get(open.size() - 1);
    Frame frame;
    if (parent == null) {
      frame = new Frame(prefix, namespace, local, 1, null);
      root = frame;
    } else {
      Map<String, ElementPath.Counter> children = parent.children;
      if (children == null) {
        children = new HashMap<>();
        parent.children = children;
      }
      String key = namespace + '\u0000' + local;
      ElementPath.Counter counter = children.get(key);
      if (counter == null && children.size() < MAX_CHILD_NAMES) {
        counter = new ElementPath.Counter();
        children.put(key, counter);
      }
      if (counter != null) {
        counter.increment();
      }
      frame = new Frame(prefix, namespace, local, counter == null ? 0 : counter.count(), counter);
    }
    for (int i = 0; i < x.getAttributeCount(); i++) {
      if (Xml.GML_32.equals(x.getAttributeNamespace(i))
          && x.getAttributeLocalName(i).equals("id")) {
        String value = x.getAttributeValue(i);
        if (Xml.isNcName(value)) {
          frame.idPrefix = nonNull(x.getAttributePrefix(i));
          frame.id = value;
        }
      }
    }
    open.add(frame);
  }

  /** The open element ends. */
  public void end() {
    open.remove(open.size() - 1);
  }

  /**
   * Whether an element is open.
   *
   * @return {@code true} inside the root element
   */
  public boolean isOpen() {
    return !open.isEmpty();
  }

  /**
   * The path of the open element.
   *
   * @return the path, or {@code null} if no element is open
   */
  public @Nullable ElementPath openPath() {
    return open.isEmpty() ? null : path(open);
  }

  /**
   * The path of the open element, or after the root element ended the path of the root.
   *
   * @return the path, or {@code null} before the root element
   */
  public @Nullable ElementPath currentPath() {
    if (!open.isEmpty()) {
      return path(open);
    }
    Frame r = root;
    return r == null ? null : path(List.of(r));
  }

  private static ElementPath path(List<Frame> frames) {
    int anchor = -1;
    for (int i = frames.size() - 1; i >= 0; i--) {
      if (frames.get(i).id != null) {
        anchor = i;
        break;
      }
    }
    List<ElementPath.Step> steps = new ArrayList<>();
    for (int i = Math.max(0, anchor); i < frames.size(); i++) {
      steps.add(frames.get(i).step(i == anchor));
    }
    return new ElementPath(anchor < 0, steps);
  }

  private static String nonNull(@Nullable String s) {
    return s == null ? "" : s;
  }
}
