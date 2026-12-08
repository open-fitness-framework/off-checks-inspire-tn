# QA Report: PROJ-6 Codelist Conformance with Pinned Codelist Snapshots

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md) · **Date:** 2026-12-08

## Summary
All 26 acceptance criteria and 9 edge cases are covered by automated tests in `./mvnw -B verify`, which is green (unit tests: 425, engine harness and plug-in JAR tests: 38, coverage 98 % instructions and 92 % branches for the module, javadoc, forbidden-apis, Error Prone + NullAway). No open bugs.

## Acceptance criteria

| ID | Result | Evidence (tests) |
|----|--------|------------------|
| AC-1 | ✅ | `CodelistConformanceCheckTest`: valid OFF 0.3 measurement definition (read by off-core), id, `decimal`, UNITLESS, range 0–1, `requiredDetails`, six `indeterminateCases`, no mention of INSPIRE |
| AC-2 | ✅ | `CodelistConformanceCheckTest.theParameterSchemaAllowsExactlyTheBindings` (`additionalProperties: false` at every level, enums) |
| AC-3 | ✅ | `CodelistConformanceCheckTest.theInterpretationStatesItsPartsInOrder` |
| AC-4 | ✅ | service file, manifest and `PinnedDefinitions` updated; `PluginJarIT`, `ManifestConsistencyTest`, `DefinitionPinsTest` green; `CodelistConformanceIT.theCheckIsRegisteredNextToTheSchemaConformityCheck` |
| AC-5 | ✅ | `MeasurementTest.featureTypesBindOnlyDirectChildrenOfThoseObjects`, `PropertyReaderTest` |
| AC-6 | ✅ | `MeasurementTest.codesAreComparedExactlyAndEachSpellingIsItsOwnGroup` |
| AC-7 | ✅ | `MeasurementTest.aPropertyWithoutHrefThatIsNotVoidIsNotAReference` |
| AC-8 | ✅ | `MeasurementTest.voidValuesCountByVoidValuesAndAreAlwaysReported` |
| AC-9 | ✅ | `MeasurementTest.elementsWithoutThePropertyAreNotCounted` |
| AC-10 | ✅ | `CodelistTest` (id/uri, last segment, missing members) |
| AC-11 | ✅ | `MeasurementTest.retiredAndSupersededCodesAreInvalidAndGroupedSeparately` |
| AC-12 | ✅ | `MeasurementTest.codesOutsideAnExtensibleListCountByExtensionValues` (open, any, narrower × three settings) |
| AC-13 | ✅ | `MeasurementTest.theValueIsTruncatedToTwelveDecimals`, `allValidCodesGiveOne` |
| AC-14 | ✅ | `MeasurementTest`: inapplicable, inconclusive (`INCOMPLETE`, `NOT_READ`), `NOT_GML_32` only counted, `CODELIST_UNAVAILABLE`, `CODELIST_INVALID`, `CHECK_PARAMETERS_INVALID` (three overlap forms), `CHECK_CONFIGURATION_INVALID`; evidence always written |
| AC-15 | ✅ | `EvidenceRulesTest.theEvidenceHasBindingsCountsFilesNamespacesAndGroups` |
| AC-16 | ✅ | `EvidenceRulesTest` (order of first occurrence, files, paths), `MeasurementTest.manyDistinctCodesAreCappedAndCountedInGroupsOmitted` |
| AC-17 | ✅ | `EvidenceRulesTest.offendingValuesThatAreNotPlainUrisNeverReachTheEvidence` (query, user info, 300 characters, text code: none in the bytes), `MessagesTest` |
| AC-18 | ✅ | `MeasurementTest.nilReasonsOutsideTheStandardOnesAndPlainUrisAreMasked`, `MessagesTest` |
| AC-19 | ✅ | `EvidenceRulesTest.theSameInputGivesTheSameBytesUnderEveryLocale` (en-US, de-DE, tr-TR) |
| AC-20 | ✅ | eleven exports in `artifacts/`, unchanged; `scripts/fetch-codelists` compares them with fresh downloads: all identical on 2026-12-08 |
| AC-21 | ✅ | `CodelistArtifactsTest.theIndexHasEverySnapshotWithItsDatedIdDigestAndPath`, `CodelistTest.everyVendoredTnSnapshotReads`, `CodelistConformanceIT.everyVendoredSnapshotResolvesAndReads` |
| AC-22 | ✅ | `CodelistArtifactsTest` (file list with URL, date, SHA-256 checked against every file; NOTICE entry with "NOT YET CONFIRMED") |
| AC-23 | ✅ | run by hand: compare mode reports unchanged files and, for a tampered copy, added items and status changes (exit 1); not referenced by `pom.xml` or CI (`CodelistArtifactsTest.theFetchScriptIsManualAndNeverPartOfTheBuild`) |
| AC-24 | ✅ | `CodelistConformanceIT`: all valid → `1`; one misspelled `formOfWay` among ten → `0.9` and one unmasked group; void `surfaceCategory` → `1` (excluded) and `0.9` (`invalid`); a RoadSurfaceCategory code as `formOfWay` → `CODE_NOT_IN_CODELIST`; absent feature type → `inapplicable`; no snapshot → `error` `CODELIST_UNAVAILABLE`; malformed file → `inconclusive` `FILE_NOT_ASSESSABLE` |
| AC-25 | ✅ | `CodelistBudgetTest` (separate JVM, `-Xmx256m`, five bindings): 100,000 links, 12 files, 301.9 MiB, 500,000 counted values, value `1`; heap pool peaks about 36–43 MiB, 4.8–5.2 s (`target/codelist-conformance-budget.txt`) |
| AC-26 | ✅ | `./mvnw -B verify` green locally on Java 21; CI runs Java 21 and 25 on the PR |

## Edge cases

| ID | Result | Test |
|----|--------|------|
| EC-1 | ✅ | `MeasurementTest.anHrefWinsOverNilReasonAndXsiNil` |
| EC-2 | ✅ | `MeasurementTest.codesAreComparedExactlyAndEachSpellingIsItsOwnGroup` |
| EC-3 | ✅ | `MeasurementTest.bindingsWithDisjointFeatureTypesEachCountTheirProperties` |
| EC-4 | ✅ | `MeasurementTest.anEmptyListMakesEveryCodeNotInItOrAnExtension` |
| EC-5 | ✅ | `MeasurementTest.retiredAndSupersededCodesAreInvalidAndGroupedSeparately` (`invalid`, `submitted`) |
| EC-6 | ✅ | capped groups counted in `groupsOmitted` by 64-bit hash (shared `Findings`), `manyDistinctCodesAreCappedAndCountedInGroupsOmitted` |
| EC-7 | ✅ | `MeasurementTest.aFileNotReadCompletelyIsInconclusiveAndNotGml32IsOnlyCounted` |
| EC-8 | ✅ | `MeasurementTest.anInterruptStopsReadingWithInterruptedException` (the engine records `CHECK_TIMEOUT`, PROJ-3) |
| EC-9 | ✅ | `MeasurementTest.codesAreComparedExactlyAndEachSpellingIsItsOwnGroup` (code with surrounding whitespace is valid) |

## Regression (PROJ-4, PROJ-5)
The shared evidence parts moved to `tn.evidence` and the element paths to `tn.gml`; all PROJ-5 tests (including the byte-exact evidence tests) pass unchanged except for imports. `BundleArtifactsTest` now picks the bundle from `artifacts.json` by its path, as the index now lists twelve artifacts. PROJ-4's generator keeps its output by default; the coded properties come only with the new option.

## Security
- No network or process API in the main code (forbidden-apis green); codelist URIs are compared, never followed.
- Snapshots are parsed with off-core's strict JSON reader with its default limits; the data with PROJ-4's hardened reader (no DTD, fixed limits).
- Planted data values (query strings, user information, overlong codes, text codes, non-standard `nilReason`s) never reach the evidence; tests prove it.
- No key- or token-like material; the snapshots contain only public registry URIs and labels.

## Notes
- Interpretation decisions recorded in `design.md`: `href` wins over `xsi:nil`; a binding without `featureTypes` overlaps every binding of the same property.
- The synthetic fixtures under `src/test/resources/fixtures/codelist/` are not schema-valid against the TN Road bundle (element order), by design: each changes one coded value.
