package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import java.util.List;
import javax.xml.namespace.QName;
import org.openfitnessframework.off.checks.inspire.tn.evidence.PathNamespaces;

/**
 * A group message: fixed English text and element names, never a value from the data. Groups are
 * keyed by {@link #key()}, which writes names as {@code {namespace}localName}; the evidence writes
 * them with the prefixes of its {@code namespaces} map ({@link #render}).
 *
 * @param parts the parts, each a {@link String} or a {@link QName} (whose prefix, if any, is the
 *     one in the document)
 */
record Message(List<Object> parts) {

  /** Copies the parts. */
  Message {
    parts = List.copyOf(parts);
  }

  /**
   * The message of an end beyond the tolerance.
   *
   * @param linkType the link's element name
   * @param start whether it is the start
   * @param property the node property of that end
   * @return the message
   */
  static Message beyond(QName linkType, boolean start, QName property) {
    return new Message(
        List.of(
            linkType,
            start
                ? " start: first point of the centreline is beyond the tolerance from the node of "
                : " end: last point of the centreline is beyond the tolerance from the node of ",
            property));
  }

  /**
   * The message of a swapped link.
   *
   * @param linkType the link's element name
   * @param startNode the start node property
   * @param endNode the end node property
   * @return the message
   */
  static Message swapped(QName linkType, QName startNode, QName endNode) {
    return new Message(
        List.of(
            linkType,
            ": first and last point of the centreline lie within the tolerance of the nodes of ",
            endNode,
            " and ",
            startNode,
            ", the link is drawn in the opposite direction"));
  }

  /**
   * The message of an end that is not assessable.
   *
   * @param linkType the link's element name
   * @param start whether it is the start
   * @param property the node property of that end
   * @param code why
   * @return the message
   */
  static Message notAssessable(QName linkType, boolean start, QName property, EndCode code) {
    return new Message(
        List.of(
            linkType,
            start ? " start (" : " end (",
            property,
            "): not assessable, " + code.reason()));
  }

  /**
   * A message of fixed text.
   *
   * @param text the text
   * @return the message
   */
  static Message text(String text) {
    return new Message(List.of(text));
  }

  /**
   * The key: the text with names as {@code {namespace}localName}.
   *
   * @return the key
   */
  String key() {
    StringBuilder sb = new StringBuilder();
    for (Object p : parts) {
      if (p instanceof QName q) {
        sb.append('{').append(q.getNamespaceURI()).append('}').append(q.getLocalPart());
      } else {
        sb.append(p);
      }
    }
    return sb.toString();
  }

  /**
   * Adds the document prefixes of the names that carry one to the evidence's map, so that {@link
   * #render} writes them with those prefixes.
   *
   * @param namespaces the evidence's prefixes
   */
  void bind(PathNamespaces namespaces) {
    for (Object p : parts) {
      if (p instanceof QName q && !q.getPrefix().isEmpty()) {
        namespaces.qualified(q.getPrefix(), q.getNamespaceURI(), q.getLocalPart());
      }
    }
  }

  /**
   * The text with names written with the evidence's prefixes.
   *
   * @param namespaces the evidence's prefixes; a new alias is added for a namespace without one
   * @return the text
   */
  String render(PathNamespaces namespaces) {
    StringBuilder sb = new StringBuilder();
    for (Object p : parts) {
      if (p instanceof QName q) {
        sb.append(namespaces.qualified(q.getNamespaceURI(), q.getLocalPart()));
      } else {
        sb.append(p);
      }
    }
    return sb.toString();
  }
}
