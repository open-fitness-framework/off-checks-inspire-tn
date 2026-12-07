package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Small synthetic schema bundles, built at test time: a mini GML schema that declares {@code
 * gml:id} as {@code xs:ID}, and a test schema with a pattern, an enumeration, numbers, nested parts
 * and an optional attribute, each changing one thing where a test needs it.
 */
final class TestBundles {

  static final String T = "http://example.org/t";
  static final String ENTRY = "https://example.org/schemas/t/1.0/t.xsd";
  static final String ENTRY_KEY = "example.org/schemas/t/1.0/t.xsd";
  static final String GML_KEY = "example.org/schemas/gml/mini-gml.xsd";

  static final String MINI_GML =
      """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema"
          targetNamespace="http://www.opengis.net/gml/3.2" attributeFormDefault="qualified">
        <xs:attribute name="id" type="xs:ID"/>
      </xs:schema>
      """;

  /** The test schema; {@code IMPORT} is replaced by the import of the mini GML schema. */
  static final String TEST_SCHEMA =
      """
      <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:t="http://example.org/t"
          xmlns:gml="http://www.opengis.net/gml/3.2" targetNamespace="http://example.org/t"
          elementFormDefault="qualified">
        IMPORT
        <xs:element name="Collection">
          <xs:complexType>
            <xs:sequence>
              <xs:element ref="t:member" minOccurs="0" maxOccurs="unbounded"/>
            </xs:sequence>
          </xs:complexType>
        </xs:element>
        <xs:element name="member">
          <xs:complexType>
            <xs:sequence><xs:element ref="t:Feature"/></xs:sequence>
          </xs:complexType>
        </xs:element>
        <xs:element name="Feature" type="t:FeatureType"/>
        <xs:complexType name="FeatureType">
          <xs:sequence>
            <xs:element name="code" type="t:Code" minOccurs="0"/>
            <xs:element name="kind" type="t:Kind" minOccurs="0"/>
            <xs:element name="count" type="xs:int" minOccurs="0"/>
            <xs:element name="part" type="t:PartType" minOccurs="0" maxOccurs="unbounded"/>
            <xs:element name="required" type="xs:string"/>
          </xs:sequence>
          <xs:attribute ref="gml:id" use="required"/>
        </xs:complexType>
        <xs:complexType name="PartType">
          <xs:sequence>
            <xs:element name="value" type="xs:int" minOccurs="0" maxOccurs="unbounded"/>
            <xs:any namespace="##other" processContents="lax" minOccurs="0" maxOccurs="unbounded"/>
          </xs:sequence>
          <xs:attribute name="size" type="xs:positiveInteger"/>
          <xs:attribute ref="gml:id"/>
        </xs:complexType>
        <xs:simpleType name="Code">
          <xs:restriction base="xs:string"><xs:pattern value="[A-Z]{3}"/></xs:restriction>
        </xs:simpleType>
        <xs:simpleType name="Kind">
          <xs:restriction base="xs:string">
            <xs:enumeration value="alpha"/>
            <xs:enumeration value="beta"/>
          </xs:restriction>
        </xs:simpleType>
      </xs:schema>
      """;

  static final String IMPORT_RELATIVE =
      "<xs:import namespace=\"http://www.opengis.net/gml/3.2\""
          + " schemaLocation=\"../../gml/mini-gml.xsd\"/>";

  private TestBundles() {}

  /** The test schema with the mini GML schema, imported by a relative location. */
  static Map<String, String> standard() {
    Map<String, String> entries = new LinkedHashMap<>();
    entries.put(ENTRY_KEY, TEST_SCHEMA.replace("IMPORT", IMPORT_RELATIVE));
    entries.put(GML_KEY, MINI_GML);
    return entries;
  }

  /** The test schema with another import line. */
  static Map<String, String> withImport(String importLine) {
    Map<String, String> entries = new LinkedHashMap<>();
    entries.put(ENTRY_KEY, TEST_SCHEMA.replace("IMPORT", importLine));
    entries.put(GML_KEY, MINI_GML);
    return entries;
  }

  /** A ZIP of UTF-8 entries, in the given order. */
  static byte[] zip(Map<String, String> entries) {
    Map<String, byte[]> bytes = new LinkedHashMap<>();
    entries.forEach((k, v) -> bytes.put(k, v.getBytes(StandardCharsets.UTF_8)));
    return zipBytes(bytes);
  }

  /** A ZIP of byte entries, in the given order, deflated. */
  static byte[] zipBytes(Map<String, byte[]> entries) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      for (Map.Entry<String, byte[]> e : entries.entrySet()) {
        ZipEntry entry = new ZipEntry(e.getKey());
        entry.setTimeLocal(LocalDateTime.of(1980, 1, 1, 0, 0, 2));
        zip.putNextEntry(entry);
        zip.write(e.getValue());
        zip.closeEntry();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }

  /** The standard bundle as bytes. */
  static byte[] standardZip() {
    return zip(standard());
  }

  /** A collection document with the given members' features. */
  static String collection(String... features) {
    StringBuilder sb =
        new StringBuilder(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<t:Collection xmlns:t=\"http://example.org/t\""
                + " xmlns:gml=\"http://www.opengis.net/gml/3.2\">\n");
    for (String f : features) {
      sb.append("  <t:member>").append(f).append("</t:member>\n");
    }
    return sb.append("</t:Collection>\n").toString();
  }

  /** A valid feature. */
  static String feature(String id) {
    return "<t:Feature gml:id=\"" + id + "\"><t:required>x</t:required></t:Feature>";
  }

  /** A feature with the given inner content before {@code t:required}. */
  static String feature(String id, String content) {
    return "<t:Feature gml:id=\"" + id + "\">" + content + "<t:required>x</t:required></t:Feature>";
  }
}
