# QA Report: PROJ-7 Reference Resolution Across the Files of a Snapshot (#22)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-08 · **Branch:** `factory/22`

## Result
**Production-ready:** Yes
- Acceptance criteria: 23 of 23 passed
- Edge cases: 10 of 10 covered
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0

All checks of `.factory/setup.json` are green locally on Java 21: `format`, `build` (`./mvnw -B verify`: 491 unit tests, 47 engine harness and plug-in JAR tests, coverage 98 % lines and 93 % branches for the module, javadoc, forbidden-apis, Error Prone + NullAway), `workflows` and `reproducible`. Java 25 runs in CI.

## Acceptance Criteria
| ID | Result | Evidence (tests) |
|----|--------|------------------|
| AC-1 | ✅ | `XmlReferenceResolutionCheckTest`: definition read and validated by off-core, id, kind `test`, no mention of INSPIRE (case-insensitive) |
| AC-2 | ✅ | `XmlReferenceResolutionCheckTest.theParameterSchemaAllowsExactlyItsMembers`: the four members, `additionalProperties: false` at every level, `fragmentScope` enum, prefixes unique `http`/`https`/`urn`, rule members required |
| AC-3 | ✅ | `XmlReferenceResolutionCheckTest.theInterpretationStatesItsPartsInOrder` |
| AC-4 | ✅ | service file, manifest and `PinnedDefinitions` updated; `ManifestConsistencyTest`, `DefinitionPinsTest`, `PluginJarIT` green; `XmlReferenceResolutionIT.theCheckIsRegisteredNextToTheOtherChecks` |
| AC-5 | ✅ | `ReferenceResolutionTest.featureTypesSelectByTheNearestEnclosingObjectAndOthersAreIgnored`, `…PropertyElementWithItsOwnGmlId…`, `voidPropertiesAreOnlyCountedAndAloneAreInapplicable` |
| AC-6 | ✅ | `ReferenceResolverTest` (all four classes), `ReferenceResolutionTest.otherCodesAndInvalidReferencesFail` |
| AC-7 | ✅ | `ReferenceResolverTest.aLocalFragmentToAnotherFile…`, `withSnapshotScopeTheOwnFileComesFirst`, `…IdInTwoOtherFilesIsAmbiguous` |
| AC-8 | ✅ | `ReferenceResolverTest.aFileFragmentCountsOnlyInItsFile`, `fileFormsOutsideAndInvalidReferences` |
| AC-9 | ✅ | `ReferenceResolverTest.absoluteReferencesAreExternalWithoutAMatchingPrefix`, `prefixesOfOneAnotherAreAllowed` |
| AC-10 | ✅ | `ReferenceResolverTest.anInternalAbsoluteReferenceIsComparedExactly`, `…FallsBackToItsFragmentInEveryFile`, `anIdentifierMatchDecidesOverTheFragment` |
| AC-11 | ✅ | `ReferenceResolverTest.identifierRulesFormIdentifiers…`, `ResolutionParametersTest.rulesThatPROJ4RejectsAreInvalid`, `ReferenceResolutionTest.anInvalidIdentifierRuleIsAnExecutionError` |
| AC-12 | ✅ | `ReferenceResolverTest` (not found, ambiguous, wrong type, resolved) |
| AC-13 | ✅ | `ReferenceResolverTest.aTargetThatCouldLieInAnIncompleteFileIsNotAssessable`, `…StaysDefiniteWhileAnotherFileIsIncomplete`, `…InAnIncompleteFileIsNotAssessableWithFileScope`, `…AbsoluteReferenceNotFoundIsNotAssessable…` |
| AC-14 | ✅ | `ReferenceResolutionTest`: configuration first, overlap (two forms), invalid rule, `aDefiniteFailureWinsOverAnUnreadFile`, `aMalformedFileGivesInconclusive…`, inapplicable, passed |
| AC-15 | ✅ | `ReferenceResolutionTest` (parameters, counts per entry and per form, identifier counts, files, namespaces, totals) |
| AC-16 | ✅ | `ReferenceResolutionTest.aMissingNode…`, `aNodeReferenceToALinkIsWrongTargetType…`, `manyDanglingReferences…` (caps, `groupsOmitted`) |
| AC-17 | ✅ | `ReferenceResolutionTest.targetsAreMaskedUnlessTheyAreIdentifiers` plants a query, user information, 300 characters and a space: none in the evidence bytes; `ReferenceTargetsTest` |
| AC-18 | ✅ | `ReferenceResolutionTest.externalReferencesAreCountedPerFormAndNeverFindings` |
| AC-19 | ✅ | `ReferenceResolutionTest.theEvidenceIsIdenticalUnderOtherLocales` (en-US, de-DE) |
| AC-20 | ✅ | the rules live in the shared package `tn.resolution` (`ResolutionParameters.read`, `ReferenceResolver.resolve(reference, targetTypes)`, `ReferenceTargets`); the check uses nothing else |
| AC-21 | ✅ | `XmlReferenceResolutionIT`: the seven cases through the engine with the packaged JAR |
| AC-22 | ✅ | `ReferenceBudgetTest`: 100,000 links, 12 files, `#id` references, `fragmentScope` `snapshot`, `-Xmx256m`: `outcome=PASSED checked=300000 resolved=300000 heapPoolPeaksSumMiB=204.8 maxHeapMiB=256.0 seconds≈5.7 datasetMiB=197.0` (figures in `target/xml-reference-resolution-budget.txt`) |
| AC-23 | ✅ | `./mvnw -B verify` green locally on Java 21; CI runs Java 21 and 25 |

## Edge Cases
- ✅ EC-1: `ReferenceResolverTest.aNestedObjectAndTheReferencingObjectItselfAreTargets`
- ✅ EC-2: `ReferenceResolverTest.aTargetThatCouldLieInAnIncompleteFileIsNotAssessable` (third reference resolves into the read part)
- ✅ EC-3: `ReferenceResolverTest.anIdentifierMatchDecidesOverTheFragment`
- ✅ EC-4: `ReferenceResolverTest.identifierRulesFormIdentifiersAndASharedOneIsAmbiguous`
- ✅ EC-5: `ReferenceResolverTest.aNestedObjectAndTheReferencingObjectItselfAreTargets`
- ✅ EC-6: `ReferenceResolutionTest.disjointFeatureTypesMayShareAPropertyAndEachReferenceIsCheckedOnce`
- ✅ EC-7: `ReferenceResolutionTest.aTargetWithSurroundingWhitespaceIsShownAsWritten`, `ReferenceResolverTest` (trimmed match)
- ✅ EC-8: `ReferenceResolutionTest.manyDanglingReferences…`; memory bounded by the caps and PROJ-4's compact index (AC-22)
- ✅ EC-9: `ReferenceResolverTest.prefixesOfOneAnotherAreAllowed`
- ✅ EC-10: `ReferenceResolutionTest.anInterruptedThreadStopsTheCheck`; reading itself is PROJ-4's

## Bugs
None open.

## Security
- No network, no processes in main code (forbidden-apis green); nothing referenced is fetched.
- Evidence contains no element text and no attribute values except `gml:id` in paths and targets that pass the AC-17 rule; reading-problem messages are fixed texts. The planted-value test proves it on the evidence bytes.
- Hardened reading is PROJ-4's (no DTD, no external entities, fixed limits).

## Automated Tests
- Unit: `ReferenceResolverTest` (19), `ResolutionParametersTest` (6), `ReferenceTargetsTest` (4), `ReferenceResolutionTest` (27), `XmlReferenceResolutionCheckTest` (7), `EvidencePartsTest` (+2), `ReferenceBudgetTest` (1, separate JVM)
- Engine harness: `XmlReferenceResolutionIT` (9)

## Screenshots
None: the plug-in has no UI.
