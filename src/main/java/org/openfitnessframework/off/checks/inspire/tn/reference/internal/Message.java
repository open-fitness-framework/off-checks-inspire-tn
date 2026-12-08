package org.openfitnessframework.off.checks.inspire.tn.reference.internal;

import java.util.ArrayList;
import java.util.List;
import javax.xml.namespace.QName;
import org.openfitnessframework.off.checks.inspire.tn.evidence.PathNamespaces;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionCode;

/**
 * A group message: fixed English text and element names, never a value from the data. Groups are
 * keyed by {@link #key()}, which writes names as {@code {namespace}localName}; the evidence writes
 * them with the prefixes of its {@code namespaces} map ({@link #render}).
 *
 * @param parts the parts, each a {@link String} or a {@link QName}
 */
record Message(List<Object> parts) {

  /** Copies the parts. */
  Message {
    parts = List.copyOf(parts);
  }

  /**
   * The message of a definitely failing reference.
   *
   * @param code the code
   * @param property the property
   * @param found the element name of the target found, for {@link ResolutionCode#WRONG_TARGET_TYPE}
   * @param expected the target types of the entry, for {@link ResolutionCode#WRONG_TARGET_TYPE}
   * @return the message
   */
  static Message of(ResolutionCode code, QName property, QName found, List<QName> expected) {
    return switch (code) {
      case TARGET_NOT_FOUND -> new Message(List.of(property, ": target not found"));
      case AMBIGUOUS_TARGET ->
          new Message(List.of(property, ": target is ambiguous, several objects match"));
      case WRONG_TARGET_TYPE -> {
        List<Object> parts = new ArrayList<>();
        parts.add(property);
        parts.add(": target is a ");
        parts.add(found);
        parts.add(", expected ");
        for (int i = 0; i < expected.size(); i++) {
          if (i > 0) {
            parts.add(" or ");
          }
          parts.add(expected.get(i));
        }
        yield new Message(parts);
      }
      case TARGET_FILE_NOT_IN_SNAPSHOT ->
          new Message(List.of(property, ": target file is not one of the snapshot's files"));
      case NO_FRAGMENT ->
          new Message(List.of(property, ": reference names a file without a fragment"));
      case INVALID_REFERENCE ->
          new Message(List.of(property, ": reference is not a valid URI reference"));
      case TARGET_NOT_ASSESSABLE ->
          new Message(
              List.of(property, ": target not found, it could lie in a file not read completely"));
    };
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
