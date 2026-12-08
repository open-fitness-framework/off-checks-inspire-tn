package org.openfitnessframework.off.checks.inspire.tn.codelist.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AC-10, AC-21, EC-4, EC-5: reading Re3gistry JSON exports. */
class CodelistTest {

  static final List<String> TN_CODELISTS =
      List.of(
          "FormOfWayValue",
          "FormOfRoadNodeValue",
          "RoadSurfaceCategoryValue",
          "LinkDirectionValue",
          "AccessRestrictionValue",
          "RoadServiceTypeValue",
          "ServiceFacilityValue",
          "RoadPartValue",
          "AreaConditionValue",
          "RestrictionTypeValue",
          "ConditionOfFacilityValue");

  private static Codelist ok(Codelist.Read read) {
    assertThat(read.detail()).isNull();
    return java.util.Objects.requireNonNull(read.codelist());
  }

  private static Codelist.Read read(String json) {
    return Codelist.read(json.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void everyVendoredTnSnapshotReads() {
    for (String name : TN_CODELISTS) {
      Codelist.Read read = Codelist.read(Measure.tnCodelist(name));
      assertThat(read.detail()).as(name).isNull();
      Codelist c = ok(read);
      assertThat(c.id()).isEqualTo("http://inspire.ec.europa.eu/codelist/" + name);
      assertThat(c.statuses())
          .isNotEmpty()
          .allSatisfy((id, status) -> {
            assertThat(id).startsWith(c.id() + "/");
            assertThat(status).isEqualTo("valid");
          });
    }
  }

  @Test
  void theFormOfWayListHasItsTwelveValidItemsAndNoExtensibility() {
    Codelist c = ok(Codelist.read(Measure.tnCodelist("FormOfWayValue")));
    assertThat(c.extensibility()).isEqualTo("none");
    assertThat(c.extensible()).isFalse();
    assertThat(c.statuses()).hasSize(12);
    assertThat(c.status("http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway"))
        .isEqualTo("valid");
    Codelist condition = ok(Codelist.read(Measure.tnCodelist("ConditionOfFacilityValue")));
    assertThat(condition.extensibility()).isEqualTo("narrower");
    assertThat(condition.extensible()).isTrue();
  }

  @Test
  void statusesAndExtensibilityComeFromTheLastSegmentOfIdOrUri() {
    Codelist c =
        ok(
            read(
                """
                {"codelist": {"id": "urn:l", "extensibility": {"id": "https://r.example/x/open/"},
                 "containeditems": [
                   {"value": {"id": "urn:l:a", "status": {"uri": "https://r.example/s/retired"}}},
                   {"value": {"id": "urn:l:a", "status": {"id": "https://r.example/s/valid"}}},
                   {"value": {"id": "urn:l:b", "status": {"id": "superseded"}}}]}}
                """));
    assertThat(c.extensibility()).isEqualTo("open");
    assertThat(c.status("urn:l:a")).isEqualTo("retired");
    assertThat(c.status("urn:l:b")).isEqualTo("superseded");
    assertThat(c.status("urn:l:c")).isNull();
  }

  @Test
  void anEmptyListReads() {
    assertThat(ok(Codelist.read(Measure.snapshot("urn:l", "none"))).statuses()).isEmpty();
  }

  @Test
  void aSnapshotWithoutTheMembersIsInvalidWithADetail() {
    assertThat(Codelist.read(new byte[] {(byte) 0xff, 1}).detail()).isEqualTo("NOT_JSON");
    assertThat(read("{\"a\": ").detail()).isEqualTo("NOT_JSON");
    assertThat(read("[1]").detail()).isEqualTo("CODELIST_MISSING");
    assertThat(read("{\"codelist\": 1}").detail()).isEqualTo("CODELIST_MISSING");
    assertThat(read("{\"codelist\": {\"id\": 1}}").detail()).isEqualTo("CODELIST_ID_MISSING");
    assertThat(read("{\"codelist\": {\"id\": \"u\"}}").detail()).isEqualTo("EXTENSIBILITY_MISSING");
    assertThat(
            read("{\"codelist\": {\"id\": \"u\", \"extensibility\": {\"id\": \"x/maybe\"}}}")
                .detail())
        .isEqualTo("EXTENSIBILITY_MISSING");
    assertThat(read("{\"codelist\": {\"id\": \"u\", \"extensibility\": {\"id\": \"/\"}}}").detail())
        .isEqualTo("EXTENSIBILITY_MISSING");
    assertThat(read("{\"codelist\": {\"id\": \"u\", \"extensibility\": {\"x\": 1}}}").detail())
        .isEqualTo("EXTENSIBILITY_MISSING");
    assertThat(read("{\"codelist\": {\"id\": \"u\", \"extensibility\": 3}}").detail())
        .isEqualTo("EXTENSIBILITY_MISSING");
    String head = "{\"codelist\": {\"id\": \"u\", \"extensibility\": {\"id\": \"x/none\"}";
    assertThat(read(head + "}}").detail()).isEqualTo("CONTAINEDITEMS_MISSING");
    assertThat(read(head + ", \"containeditems\": [1]}}").detail()).isEqualTo("ITEM_ID_MISSING");
    assertThat(read(head + ", \"containeditems\": [{\"value\": 1}]}}").detail())
        .isEqualTo("ITEM_ID_MISSING");
    assertThat(read(head + ", \"containeditems\": [{\"value\": {\"id\": 2}}]}}").detail())
        .isEqualTo("ITEM_ID_MISSING");
    assertThat(read(head + ", \"containeditems\": [{\"value\": {\"id\": \"i\"}}]}}").detail())
        .isEqualTo("ITEM_STATUS_MISSING");
    assertThat(
            read(head + ", \"containeditems\": [{\"value\": {\"id\": \"i\", \"status\": {}}}]}}")
                .detail())
        .isEqualTo("ITEM_STATUS_MISSING");
  }
}
