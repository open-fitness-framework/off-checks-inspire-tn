package org.openfitnessframework.off.checks.inspire.tn.evidence;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.openfitnessframework.off.checks.inspire.tn.gml.ElementPath;
import org.openfitnessframework.off.checks.inspire.tn.gml.HardenedXml;

/**
 * Writes paths and collects the prefixes used in them with their namespaces (the evidence's {@code
 * namespaces} map). A prefix is that of the document; if two documents use one prefix for different
 * namespaces, the later one gets a numbered alias.
 */
public final class PathNamespaces {

  private final Map<String, String> map = new TreeMap<>(CodePoints::compare);

  /** No prefixes yet. */
  public PathNamespaces() {}

  /**
   * The prefixes used so far and their namespace URIs, sorted by code points.
   *
   * @return the map
   */
  public Map<String, String> map() {
    return Collections.unmodifiableMap(map);
  }

  /**
   * Writes a path: {@code prefix:name[@gml:id='id']} for the anchor, then the names down to the
   * element concerned with a 1-based index only where siblings of the same name exist; a path
   * without anchor starts with {@code /} at the root.
   *
   * @param path the path
   * @return the text
   */
  public String render(ElementPath path) {
    StringBuilder sb = new StringBuilder();
    if (path.rooted()) {
      sb.append('/');
    }
    List<ElementPath.Step> steps = path.steps();
    for (int i = 0; i < steps.size(); i++) {
      ElementPath.Step s = steps.get(i);
      if (i > 0) {
        sb.append('/');
      }
      sb.append(name(s.prefix(), s.namespace(), s.localName()));
      String id = s.id();
      String idPrefix = s.idPrefix();
      if (id != null && idPrefix != null) {
        sb.append("[@")
            .append(name(idPrefix, HardenedXml.gmlNamespace(), "id"))
            .append("='")
            .append(id)
            .append("']");
      } else if (s.indexed()) {
        sb.append('[').append(s.index()).append(']');
      }
    }
    return sb.toString();
  }

  /**
   * Writes an element name for a message: {@code prefix:local} with a prefix already in the map for
   * its namespace (the first by code points, the empty prefix last), else with a new alias {@code
   * ns} (numbered if taken) that is added to the map. A name without namespace is its local name.
   *
   * @param namespace the namespace URI ({@code ""} for none)
   * @param local the local name
   * @return the text
   */
  public String qualified(String namespace, String local) {
    if (namespace.isEmpty()) {
      return local;
    }
    for (Map.Entry<String, String> e : map.entrySet()) {
      if (!e.getKey().isEmpty() && e.getValue().equals(namespace)) {
        return e.getKey() + ":" + local;
      }
    }
    return alias("ns", namespace) + ":" + local;
  }

  /**
   * Writes an element name with the prefix it has in the document: {@code prefix:local}, with the
   * prefix added to the map if it is free, else as in {@link #render} (numbered if taken by another
   * namespace).
   *
   * @param prefix the prefix in the document ({@code ""} for none)
   * @param namespace the namespace URI ({@code ""} for none)
   * @param local the local name
   * @return the text
   */
  public String qualified(String prefix, String namespace, String local) {
    return prefix.isEmpty() ? qualified(namespace, local) : name(prefix, namespace, local);
  }

  private String name(String prefix, String namespace, String local) {
    if (namespace.isEmpty()) {
      return local;
    }
    String alias = alias(prefix, namespace);
    return alias.isEmpty() ? local : alias + ":" + local;
  }

  private String alias(String prefix, String namespace) {
    String candidate = prefix;
    int n = 1;
    while (true) {
      String bound = map.get(candidate);
      if (bound == null) {
        map.put(candidate, namespace);
        return candidate;
      }
      if (bound.equals(namespace)) {
        return candidate;
      }
      n++;
      candidate = (prefix.isEmpty() ? "ns" : prefix) + "_" + n;
    }
  }
}
