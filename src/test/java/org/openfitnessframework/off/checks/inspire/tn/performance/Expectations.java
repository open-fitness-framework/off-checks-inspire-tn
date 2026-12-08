package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Planted;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.checks.inspire.tn.plugin.EngineHarness.RecordResult;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.model.ExecutionStatus;
import org.openfitnessframework.off.core.model.Outcome;

/**
 * The result rules of PROJ-10 (AC-11, AC-12): what each statement must report for a recorded
 * dataset, derived from its files, objects and planted defects, and the comparison with the records
 * the engine returned.
 */
final class Expectations {

  /**
   * The OFE's default caps (design system: {@code maxErrorGroups}, {@code maxOccurrencesPerGroup}).
   */
  static final int DEFAULT_CAP = 100;

  private Expectations() {}

  /**
   * One count in a statement's evidence.
   *
   * @param pointer the JSON pointer into the evidence
   * @param label what it counts, for the summary
   * @param planted the expected value
   */
  record Count(String pointer, String label, long planted) {}

  /**
   * What one statement must report.
   *
   * @param statement the statement name
   * @param outcome the EARL outcome of a test, or {@code null} for the measurement
   * @param value the measurement's value, or {@code null} for a test
   * @param counts the counts in the evidence
   */
  record Expected(
      String statement, @Nullable Outcome outcome, @Nullable String value, List<Count> counts) {}

  /**
   * One compared count.
   *
   * @param statement the statement name
   * @param label what it counts
   * @param pointer the JSON pointer into the evidence
   * @param planted the expected value
   * @param reported the value in the evidence, or {@code null} if missing
   */
  record Row(
      String statement, String label, String pointer, long planted, @Nullable Long reported) {
    boolean ok() {
      return reported != null && reported == planted;
    }
  }

  /**
   * The expectations for a recorded dataset.
   *
   * @param d the record
   * @return one per statement, in statement order
   */
  static List<Expected> of(Recorded d) {
    Planted p = d.planted();
    boolean defects = d.variant() == Variant.DEFECTS;
    long links = d.size().links();
    long files = d.files().size();
    long linkFilesWithErrors =
        Math.min(d.size().regions(), p.schemaErrors()); // spread equally over the regions
    long counted = 4 * links;
    long wrong = p.wrongCodeTotal();
    long dangling = p.danglingNodeReferences();
    long moved = p.movedEnds();

    List<Count> schema =
        List.of(
            new Count("/counts/files", "files", files),
            new Count("/counts/valid", "valid files", files - linkFilesWithErrors),
            new Count("/counts/invalid", "invalid files", linkFilesWithErrors),
            new Count("/counts/notAssessable", "files not assessable", 0),
            new Count("/counts/errors", "schema errors", p.schemaErrors()),
            new Count("/counts/warnings", "schema warnings", 0));

    List<Count> codelist = new ArrayList<>();
    codelist.add(new Count("/counts/read", "files read", files));
    codelist.add(new Count("/counts/countedValues", "counted coded values", counted));
    codelist.add(new Count("/counts/validValues", "valid coded values", counted - wrong));
    codelist.add(new Count("/counts/invalidValues", "invalid coded values", wrong));
    codelist.add(
        new Count(
            "/counts/groups",
            "groups of wrong codes",
            p.wrongCodes().values().stream().filter(c -> c > 0).count()));
    String[] properties = {"formOfWay", "surfaceCategory", "direction", "restriction"};
    String[] codelists = {
      "FormOfWayValue", "RoadSurfaceCategoryValue", "LinkDirectionValue", "AccessRestrictionValue"
    };
    for (int i = 0; i < properties.length; i++) {
      long w = 0;
      for (Map.Entry<String, Long> e : p.wrongCodes().entrySet()) {
        if (e.getKey().contains("/" + codelists[i] + "/")) {
          w += e.getValue();
        }
      }
      codelist.add(
          new Count(
              "/bindings/" + i + "/counts/notInCodelist",
              properties[i] + ": codes not in codelist",
              w));
    }

    List<Count> reference =
        List.of(
            new Count("/counts/read", "files read", files),
            new Count("/counts/checked", "references checked", 6 * links),
            new Count("/counts/resolved", "references resolved", 6 * links - dangling),
            new Count("/counts/unresolved", "references unresolved", dangling),
            new Count(
                "/properties/0/counts/unresolvedByCode/TARGET_NOT_FOUND",
                "net:startNode: target not found",
                p.danglingStartNodes()),
            new Count(
                "/properties/1/counts/unresolvedByCode/TARGET_NOT_FOUND",
                "net:endNode: target not found",
                p.danglingEndNodes()),
            new Count("/properties/2/counts/resolved", "net:element: resolved", 4 * links),
            new Count("/counts/notAssessable", "references not assessable", 0),
            new Count("/counts/external", "external references", 0));

    List<Count> topology =
        List.of(
            new Count("/totals/read", "files read", files),
            new Count("/counts/links", "links", links),
            new Count("/counts/endsAssessed", "ends assessed", 2 * links - dangling),
            new Count("/counts/within", "ends within 0.5 m", 2 * links - dangling - moved),
            new Count("/counts/beyond", "ends beyond 0.5 m", moved),
            new Count("/counts/swappedLinks", "swapped links", 0),
            new Count(
                "/counts/notAssessableByCode/NODE_NOT_RESOLVED",
                "ends not assessable (node not resolved)",
                dangling),
            new Count("/counts/notAssessable", "ends not assessable", dangling),
            new Count("/histogram/0/count", "ends at most 0.001 m", 2 * links - dangling - moved),
            new Count("/histogram/4/count", "ends above 1 m and at most 10 m", moved));

    return List.of(
        new Expected("schema", defects ? Outcome.FAILED : Outcome.PASSED, null, schema),
        new Expected("codelist", null, share(counted - wrong, counted), codelist),
        new Expected("reference", defects ? Outcome.FAILED : Outcome.PASSED, null, reference),
        new Expected("topology", defects ? Outcome.FAILED : Outcome.PASSED, null, topology));
  }

  /** The codelist value: valid / counted, truncated to 12 decimals, without trailing zeros. */
  static String share(long valid, long counted) {
    BigDecimal v =
        BigDecimal.valueOf(valid)
            .divide(BigDecimal.valueOf(counted), 12, RoundingMode.DOWN)
            .stripTrailingZeros();
    return v.signum() == 0 ? "0" : v.toPlainString();
  }

  /**
   * The judgement of one statement's record.
   *
   * @param expected what it must report
   * @param record the record, or {@code null} if the engine returned none
   * @param rows the compared counts are added here
   * @return the problems, empty if the record is as expected
   */
  static List<String> judge(Expected expected, @Nullable RecordResult record, List<Row> rows) {
    List<String> problems = new ArrayList<>();
    String name = expected.statement();
    if (record == null) {
      problems.add(name + ": no record");
      return problems;
    }
    for (String code : record.limitationCodes()) {
      switch (code) {
        case "CHECK_TIMEOUT" ->
            problems.add(name + ": CHECK_TIMEOUT, the OFE's check timeout passed");
        case "CHECK_FAILED" ->
            problems.add(name + ": CHECK_FAILED, the check threw or broke the SPI");
        default -> problems.add(name + ": unexpected limitation " + code);
      }
    }
    if (expected.outcome() != null) {
      if (record.outcome() != expected.outcome()) {
        problems.add(
            name + ": outcome " + describe(record) + ", expected " + spec(expected.outcome()));
      }
    } else {
      String value = record.value() == null ? null : record.value().value();
      if (record.status() != ExecutionStatus.COMPLETED
          || !java.util.Objects.equals(expected.value(), value)) {
        problems.add(
            name + ": " + describe(record) + ", expected completed with value " + expected.value());
      }
    }
    if (record.evidence().size() != 1) {
      problems.add(name + ": " + record.evidence().size() + " evidence files, expected 1");
      return problems;
    }
    JsonObject evidence = JsonTree.parse(record.evidence().get(0).bytes(), name + " evidence");
    for (Count c : expected.counts()) {
      Long reported = JsonTree.optionalNumber(evidence, c.pointer()).orElse(null);
      Row row = new Row(name, c.label(), c.pointer(), c.planted(), reported);
      rows.add(row);
      if (!row.ok()) {
        problems.add(
            name
                + ": "
                + c.label()
                + " "
                + (reported == null ? "missing" : reported)
                + ", planted "
                + c.planted()
                + " ("
                + c.pointer()
                + ")");
      }
    }
    problems.addAll(caps(name, evidence));
    return problems;
  }

  /** The listed groups and occurrences respect the default caps, and {@code truncated} agrees. */
  static List<String> caps(String name, JsonObject evidence) {
    List<String> problems = new ArrayList<>();
    List<JsonValue> groups = JsonTree.array(evidence, "/groups");
    long omitted =
        JsonTree.optionalNumber(evidence, "/counts/groupsOmitted")
            .or(() -> JsonTree.optionalNumber(evidence, "/totals/groupsOmitted"))
            .orElse(0L);
    boolean truncated =
        JsonTree.bool(evidence, "/counts/truncated")
            || JsonTree.bool(evidence, "/totals/truncated");
    if (groups.size() > DEFAULT_CAP) {
      problems.add(name + ": " + groups.size() + " groups listed, cap " + DEFAULT_CAP);
    }
    boolean cut = omitted > 0;
    for (JsonValue g : groups) {
      long count = JsonTree.number(g, "/count");
      int listed = JsonTree.array(g, "/occurrences").size();
      long expectedListed = Math.min(count, DEFAULT_CAP);
      if (listed != expectedListed) {
        problems.add(
            name
                + ": group "
                + JsonTree.optionalString(g, "/code")
                    .or(() -> JsonTree.optionalString(g, "/constraint"))
                    .orElse("?")
                + " lists "
                + listed
                + " of "
                + count
                + " occurrences, expected "
                + expectedListed);
      }
      cut |= count > DEFAULT_CAP;
    }
    if (truncated != cut) {
      problems.add(name + ": truncated is " + truncated + ", expected " + cut);
    }
    return problems;
  }

  static String describe(RecordResult r) {
    if (r.outcome() != null) {
      return spec(r.outcome());
    }
    String status = r.status() == null ? "no status" : r.status().specName();
    return r.value() == null ? status : status + " with value " + r.value().value();
  }

  static String spec(@Nullable Outcome o) {
    return o == null ? "none" : o.specName();
  }
}
