# QA Report: PROJ-5 XML Schema Conformity with a Pinned Schema Bundle (#14)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-07 · **Commit:** branch `factory/14` (see the PR for the verified commit)

## Result
**Production-ready:** Yes. The AC-27 empty-directory case (B-1) was decided by the human on 2026-12-08 (answer A): the engine's refusal is intended.
- Acceptance criteria: 28 of 28 passed. For AC-27's empty-directory case, the human's decision applies (B-1).
- Edge cases: 12 of 12 passed
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0 (B-1 resolved by decision). Two defects found during QA were fixed (see "Fixed during QA").

## Acceptance Criteria
- ✅ AC-1: the definition is read and validated with off-core; its id and `kind` `test` are correct. The `parameterSchema` has exactly `schema` and `entrySchemas`, both required, with `additionalProperties: false` at every level. The document does not contain "INSPIRE" in any case (`XmlSchemaConformityCheckTest`).
- ✅ AC-2: the interpretation has the parts INPUT, SCHEMAS, OUTCOME, WARNINGS, EVIDENCE and NOT SAID in this order. It states the four limit values, XML Schema 1.0 and the configuration defaults.
- ✅ AC-3: the check is in the service file and the manifest, and its definition is pinned. PROJ-3's consistency and pin tests pass on the packaged JAR (`PluginJarIT`), and the engine registers the check from the JAR (`XmlSchemaConformityIT`).
- ✅ AC-4: entries are keyed `<host>/<path>`. Relative imports resolve per RFC 3986, and http and https lead to the same entry. An import without a location is accepted only if another schema declares its namespace (`BundleUrlsTest`, `BundleProblemsTest`).
- ✅ AC-5: `xsi:schemaLocation` and `xsi:noNamespaceSchemaLocation` point to a local HTTP server and a local file; the server receives 0 requests and the element stays undeclared. QA added the same proof for imports inside the bundle (`file:` and live HTTP locations): they are `SCHEMA_MISSING` and the server receives 0 requests.
- ✅ AC-6: a missing artifact gives UNAVAILABLE. Not a ZIP, a missing entry, a missing import or include, a non-compiling set and XML Schema 1.1 (`xs:assert`) each give INVALID. The reason is always `EXECUTION_ERROR` (answer A), no file is validated, and the evidence names the URL or entry.
- ✅ AC-7: absolute names, `..`, backslash, duplicates, more than 10,000 entries and more than 256 MiB each give INVALID. Reading is in memory and stops at the limit (`SchemaBundleTest`).
- ✅ AC-8: PROJ-4's hardened reading is shared through `HardenedXml`; all PROJ-4 tests still pass. A well-formed file without GML (NOT_GML_32) is validated. Invalid and duplicate `gml:id` values appear as `cvc-datatype-valid`, `cvc-attribute.3` and `cvc-id.2`.
- ✅ AC-9: each step of the precedence is tested: inapplicable, failed (also with an unassessable file next to it, and for not-well-formed and encoding errors), cantTell `INCONCLUSIVE` with `FILE_NOT_ASSESSABLE` (DOCTYPE, too many attributes, unreadable file), and passed.
- ✅ AC-10: three invalid features in one file give 6 errors in exact counts. Errors before a reading stop still count (EC-12).
- ✅ AC-11: warnings are counted per file and in total and never become findings (unit test on the validator's handler). Note: no data input was found that makes the JDK validator warn with a fixed schema set, so the end-to-end count is always 0 in practice.
- ✅ AC-12: with the vendored bundle, TN-RO plus WFS passes. TN-RO alone fails with exactly `cvc-elt.1.a` at `/wfs:FeatureCollection`.
- ✅ AC-13: exactly one evidence file (`application/json`, role LOG), also when the bundle or the configuration is unusable (unit tests and IT).
- ✅ AC-14: member order, counts and file lines are checked, the `namespaces` map only holds prefixes used in paths, and the problem member is present when there is one.
- ✅ AC-15: groups are keyed by constraint and masked message across files, listed in order of the first occurrence (file path order, then line and column), with exact counts and file counts.
- ✅ AC-16: distinctive planted values (element text, attribute value, invalid `gml:id`, mixed text) do not appear in the evidence bytes. Patterns and enumerations from the schema are kept.
- ✅ AC-17: the evidence bytes under `de-DE` and `en-US` are identical and the messages are English (the validator's locale is `Locale.ROOT`).
- ✅ AC-18: paths anchor at a valid `gml:id`. Reordering, whitespace changes and added members do not change the paths. Without an anchor the path is positional from the root with sibling indexes, and the document's own prefixes are used.
- ✅ AC-19: the caps limit groups and occurrences, `groupsOmitted` and `truncated` are correct, and totals stay exact. Unknown members, 0, 10001, a string, 1.5, -3 and null each give `CHECK_CONFIGURATION_INVALID` naming the member. The bounds 1 and 10,000 are accepted. Through the engine as well (IT).
- ✅ AC-20: the same input gives identical bytes; no unmasked message or schema text appears in the evidence.
- ✅ AC-21: the ZIP has 82 entries, sorted, STORED, at a fixed time and without extra fields. A rebuild from its entries gives the committed digest, and `scripts/build-schema-bundle` reproduces it from a fresh download.
- ✅ AC-22: every ZIP entry matches the file list (URL → entry key, retrieval date, SHA-256).
- ✅ AC-23: `artifacts.json` has the id with the date and the digest; the engine harness resolves the bundle from `artifacts/`.
- ✅ AC-24: through the engine, offline, with both entry schemas, the valid fixture passes, so the closure compiles.
- ✅ AC-25: the NOTICE groups (INSPIRE CC BY 4.0 / 2011/833/EU, OGC, ISO 19139 "not yet confirmed", W3C) and the GML 3.2.2 note are present.
- ✅ AC-26: the script compares (prints a diff per URL) and writes with `--write`. Neither `pom.xml` nor `.github/` reference it.
- ✅ AC-27: through the engine, valid single file ✅, split files ✅, one error with exactly one group ✅, DOCTYPE gives cantTell `FILE_NOT_ASSESSABLE` ✅, and no bundle gives `SCHEMA_BUNDLE_UNAVAILABLE` ✅. An empty directory cannot be bound (off-engine PROJ-4 AC-11, `EMPTY_SNAPSHOT`); per the human's decision the IT pins this refusal and `inapplicable` is tested directly on the check (B-1).
- ✅ AC-28: 100,000 generated links (12 files, 203.2 MiB) in a JVM with `-Xmx512m` completed with no out-of-memory error. The heap pool peak was 173.5 MiB and the run took 11.6 s (`target/schema-validation-budget.txt`). PROJ-4's generator output is not schema-valid (300,036 errors in 6 groups), which also exercises the caps at scale.

## Edge Cases
- ✅ EC-1: an entry schema that is not in the bundle (including a `file:` URL) gives `SCHEMA_MISSING` and names the URL.
- ✅ EC-2: an element from an undeclared namespace gives `cvc-elt.1.a` at the root and `cvc-complex-type.2.4.a` inside, so the outcome is failed.
- ✅ EC-3: an unknown `xsi:type` gives `cvc-elt.4.2`, with the type name masked.
- ✅ EC-4: a duplicate `gml:id` gives `cvc-id.2` (plus `cvc-attribute.3`) as a normal error.
- ✅ EC-5: extra entries in the bundle are ignored (the TN bundle and the test bundles).
- ✅ EC-6: the entry schemas in reverse order give the same outcome, and the evidence lists them as given.
- ✅ EC-7: 20,000 identical errors form one group with the exact count and 100 occurrences.
- ✅ EC-8: 5,000 distinct messages: 100 groups are listed, 4,900 are omitted, and the totals are exact.
- ✅ EC-9: a missing required element keeps its message unchanged.
- ✅ EC-10: through the engine, a large file with a 1 s deadline gives `CHECK_TIMEOUT`; an interrupted thread stops the check (unit test).
- ✅ EC-11: an invalid own `gml:id` falls back to positional paths, or to the next valid anchor for descendants.
- ✅ EC-12: errors followed by a limit stop make the file `invalid`, and both the errors and the problem are listed.

## Bugs
- **B-1 (Medium, contract conflict, not a code defect):** AC-27 expects an empty directory snapshot to give `earl:inapplicable` through the engine harness. off-engine 0.1.0 refuses such an order before any check runs (`EMPTY_SNAPSHOT`, `OffEngine` after the snapshot scan). · Steps: run the IT with `Snapshot.directory(<empty dir>)` · Expected: a record with `earl:inapplicable` · Actual: the engine rejects the order. The check's own rule (no files gives inapplicable) holds and is tested directly. **Resolved (2026-12-08, answer A):** the refusal is intended because an empty directory cannot be bound at all (off-engine PROJ-4 AC-11). The direct unit test for `inapplicable` and the IT that pins `EMPTY_SNAPSHOT` stay; no off-engine issue is needed.

## Fixed during QA
- The bundle digest depended on the time zone: at 1980-01-01 00:00:00 the JDK writes an extended timestamp in the local zone. The bundle was rebuilt at 00:00:02; it now has the same digest in UTC, Europe/Berlin, America/New_York and Asia/Tokyo, and the fresh download reproduces it.
- Masking: a data value that imitates the message text could have shifted the split. Data arguments are now greedy and the split is proven against the element's values.

## Security
- No findings. The following were checked:
  - No network access or local file access through data hints or bundle imports (tested with a live local server and local files).
  - DOCTYPE is refused, so no XXE.
  - The ZIP is read in memory only, with name checks (no zip slip) and entry and size limits (no zip bomb).
  - Secure processing is on for the schema factory and the validator, with empty `ACCESS_EXTERNAL_*`.
  - The evidence never contains data values (planted-value test). Exception messages carry no data.
  - forbidden-apis keeps `java.net` and processes out of main code. gitleaks found nothing.

## Automated Tests
- Unit tests: 371, all green, including the new `schema` packages:
  - BundleUrls, SchemaBundle, BundleProblems, Masking, Parts, Validation, Evidence, TnRoad, BundleArtifacts, SchemaBudget
  - check metadata
- Integration tests: 28 green, including `XmlSchemaConformityIT` (9) on the packaged JAR.
- Coverage: 97.2 % lines and 92.4 % branches overall; `schema.internal` has 96.3 % lines and 89.2 % branches.
- Checks: format, build (`./mvnw -B verify`), workflows (actionlint) and reproducible all green.

## Screenshots
None. This is a library plug-in without a UI.
- The CI matrix showed that Java 25 compiles a schema document with a `DOCTYPE` although the schema factory's `disallow-doctype-decl` feature is set (Java 21 refuses it). The check now detects a document type declaration in every bundle schema itself and reports `SCHEMA_BUNDLE_INVALID` (`SCHEMA_SET_DOES_NOT_COMPILE`) on every JDK. Tested for an imported and an entry schema; green on Java 21 and 25 in CI.
