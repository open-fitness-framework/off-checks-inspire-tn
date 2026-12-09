# PROJ-6: Codelist Conformance with Pinned Codelist Snapshots

**Status:** Planned
**Created:** 2026-12-07

## Dependencies
- PROJ-3 (Plug-in wiring): plug-in JAR, manifest consistency, definition pins, engine harness
- PROJ-4 (GML reading): files, outcomes, references (`xlink:href`), void properties, objects with their element names
- PROJ-5 (XML schema conformity): the first check in the main JAR, the evidence rule of `docs/design-system.md` as first built, the TN Road fixtures

## User Stories
- As an issuer, I want to report the share of coded values that are valid values of pinned codelists, so that consumers can judge whether a dataset's classifications (form of way, road surface, link direction, access restrictions, …) can be trusted for their purpose.
- As a profile author, I want to bind each property to a pinned codelist snapshot and decide per binding how extensible codelists and void values count, and set my own threshold on the share, so that one definition serves strict and tolerant uses.
- As a data producer reading the evidence, I want every wrong code shown with its value, its count and its occurrences, so that I can tell a typo from an outdated or misplaced code and fix it.
- As an operator, I want nothing fetched at check time and no value reported when files could not be read, so that a report never states a share that the data does not support.

## Out of Scope
- Anything INSPIRE-specific in the definition: it is generic; INSPIRE comes in only through the bindings and the pinned snapshots
- Codes written as element text or XSD enumerations (e.g. `tn-ro:functionalClass` in TN Road 4.0 is an XSD enumeration and is validated by PROJ-5)
- Completeness: absent properties are not counted (a separate definition)
- Accepting codes by status other than `valid` (e.g. `superseded` during a transition): a later definition version if needed
- Checking whether a value of a `narrower` codelist is really narrower than a listed value (needs the extension register)
- Fetching codelists or following codelist URIs
- The correspondence with the INSPIRE abstract test suite and the Reference Validator: documented in the example profile (PROJ-9) and the README (PROJ-11)
- The full-size performance run (PROJ-10); releasing the snapshots (PROJ-12); publishing to the OFC (PROJ-13)

## Acceptance Criteria

**Definition and registration**
- [ ] AC-1: Given the main JAR, then it contains `definitions/codelist-conformance-1.0.json`: a valid OFF 0.3 `AssertionDefinition` (validated with off-core) with `id` `https://open-fitness-framework.org/defs/codelist-conformance/1.0`, `kind` `measurement`, `valueType` `decimal`, `unit` `http://qudt.org/vocab/unit/UNITLESS`, `range` 0 to 1, the required details `countedValues` and `validValues` (integer strings), and `indeterminateCases` that list every case of AC-14. The document does not mention INSPIRE.
- [ ] AC-2: Given the `parameterSchema`, then it allows exactly one member, `bindings`: a non-empty array of objects with exactly `property` (an element name: `namespace` and `localName`), optionally `featureTypes` (a non-empty array of element names), `codelist` (an `ArtifactRef`), optionally `extensionValues` (`invalid`, `valid` or `excluded`) and optionally `voidValues` (`excluded`, `invalid` or `valid`); `additionalProperties` is `false` at every level.
- [ ] AC-3: Given the definition's `interpretation`, then it states, in the order of `docs/design-system.md`: the input (PROJ-4's file rules and limits), what a coded value is, how it is compared, how snapshots are read (statuses, extensibility), how `extensionValues` and `voidValues` count with their defaults, how the value is computed, the indeterminate cases, the evidence with the check configuration caps and the unmasked-code rule, and what the definition does not say.
- [ ] AC-4: Given the main JAR, then the check `https://open-fitness-framework.org/ofe/checks/codelist-conformance` is in the service file and the plug-in manifest with this definition, the definition is in the pin list, PROJ-3's tests pass, and the engine harness registers it next to the schema conformity check.

**Coded values**
- [ ] AC-5: Given a binding, then every element of the data with the binding's `property` name is a bound property; with `featureTypes`, only those that are direct children of an object whose element name is one of them. Its coded value is its `xlink:href` (PROJ-4), with leading and trailing whitespace removed.
- [ ] AC-6: Given a bound property with an `xlink:href`, then the code is compared exactly with the `id`s of the snapshot's items: no case folding, no `http`/`https` equivalence, no trailing-slash tolerance.
- [ ] AC-7: Given a bound property that has neither an `xlink:href` nor is void (e.g. a code written as element text), then it is an invalid coded value with the code `CODE_NOT_A_REFERENCE`.
- [ ] AC-8: Given a bound property that is void (PROJ-4: `xsi:nil="true"`, or empty with `nilReason`), then it counts by the binding's `voidValues`: `excluded` (default) leaves it out of numerator and denominator, `invalid` counts it as invalid, `valid` as valid; it is always reported under `CODE_VOID` with its `nilReason`.
- [ ] AC-9: Given an element of the data without the property, then nothing is counted for it.

**Codelist snapshots**
- [ ] AC-10: Given a binding's `codelist` artifact, then it is read as a Re3gistry JSON export: `codelist.id`, the codelist's `extensibility`, and for each item of `codelist.containeditems` its `value.id` and `value.status`. Statuses and extensibility are read from the last path segment of their `id`/`uri`, so any Re3gistry instance works.
- [ ] AC-11: Given a code, then it is valid only if it equals the `id` of an item with status `valid`. A code that equals an item with status `retired` or `superseded` is invalid with the code `CODE_RETIRED` or `CODE_SUPERSEDED`; any other code is invalid with `CODE_NOT_IN_CODELIST`, except under AC-12.
- [ ] AC-12: Given a codelist whose extensibility is `open`, `any` or `narrower`, then a code that matches no item is reported under `CODE_EXTENSION` and counts by the binding's `extensionValues`: `invalid` (default), `valid`, or `excluded` from numerator and denominator. With extensibility `none` it is `CODE_NOT_IN_CODELIST`.

**Value and indeterminate cases**
- [ ] AC-13: Given the counted coded values of all bindings of the statement, then the result has `executionStatus` `completed`, the details `countedValues` (denominator) and `validValues` (numerator) as integer strings, and the value `validValues / countedValues` truncated downward to 12 decimal places, written without trailing zeros (e.g. 987 of 1000 give `0.987`, 2 of 3 give `0.666666666666`, all give `1`, none give `0`).
- [ ] AC-14: Given the indeterminate cases, then the result has no value and is, following the rule "Why a check cannot tell" in `docs/design-system.md` (the code is the record's single limitation line and is in the evidence):
  - `inapplicable` if no coded value is counted (no bound property in the data, or all were excluded), without a limitation;
  - `inconclusive` with `FILE_NOT_ASSESSABLE` if any file has the PROJ-4 outcome `NOT_READ` or `INCOMPLETE`; files with `NOT_GML_32` are only counted in the evidence;
  - `error` with `CODELIST_UNAVAILABLE` if a binding's snapshot is not available, or `CODELIST_INVALID` if it is not valid JSON or lacks the members of AC-10;
  - `error` with `CHECK_PARAMETERS_INVALID` if two bindings of the statement name the same property with overlapping `featureTypes` (or both without), so that no value is counted twice;
  - `error` with `CHECK_CONFIGURATION_INVALID` for an invalid check configuration (design system).

  The evidence is still written and lists everything that was read.

**Evidence** (the evidence rule of `docs/design-system.md`)
- [ ] AC-15: Given any run that reached `execute`, then it produces exactly one JSON evidence file (`application/json`, role `LOG`) with: the definition id; per binding the property, `featureTypes`, the snapshot's `ArtifactRef` and `codelist.id`, the effective `extensionValues` and `voidValues`, and the counts (bound properties, valid, invalid, void, extension, retired or superseded, not a reference, counted); the file lines with PROJ-4 outcomes; the totals; the `namespaces` map; and the groups.
- [ ] AC-16: Given findings, then they are grouped by code and masked message, with exact counts, the number of files, and occurrences with file, line, column and `gml:id`-anchored path; groups in order of first occurrence; caps `maxErrorGroups` and `maxOccurrencesPerGroup` from the check configuration (default 100 each).
- [ ] AC-17: Given an offending code that is a plain absolute URI (scheme `http`, `https` or `urn`; at most 256 characters; no whitespace, no user information, no query, no fragment), then it stays unmasked in the message, e.g. `'http://inspire.ec.europa.eu/codelist/FormOfWayValue/singelCarriageway' is not in codelist 'http://inspire.ec.europa.eu/codelist/FormOfWayValue'`, so that each distinct wrong code forms its own group. Any other offending value is masked as `{value}`. A test plants a code with a query string, one with user information, one of 300 characters and a text code, and finds none of them in the evidence bytes.
- [ ] AC-18: Given a void value, then its group message names the `nilReason` if it is `inapplicable`, `missing`, `template`, `unknown`, `withheld` or a plain absolute URI (AC-17), and masks it otherwise (e.g. `other:…`).
- [ ] AC-19: Given the same snapshot, bindings, snapshots and check configuration, then the evidence bytes are identical, also under the JVM default locales `en-US` and `de-DE`.

**TN codelist snapshots**
- [ ] AC-20: Given `artifacts/`, then it contains the registry's English JSON export, unchanged, of each of these codelists, retrieved from `http://inspire.ec.europa.eu/codelist/<Name>/<Name>.en.json`: FormOfWayValue, FormOfRoadNodeValue, RoadSurfaceCategoryValue, LinkDirectionValue, AccessRestrictionValue, RoadServiceTypeValue, ServiceFacilityValue, RoadPartValue, AreaConditionValue, RestrictionTypeValue, ConditionOfFacilityValue.
- [ ] AC-21: Given `artifacts/artifacts.json`, then each snapshot is listed with the id `https://open-fitness-framework.org/artifacts/inspire-codelists/<Name>/<retrieval date as YYYY-MM-DD>`, its digest and path, and the engine harness resolves each of them; every snapshot reads without `CODELIST_INVALID`.
- [ ] AC-22: Given the snapshots, then a file list records for each its URL, retrieval date and SHA-256, and a test checks every snapshot file against it; `NOTICE` has an entry for the INSPIRE registry codelists with source, retrieval date and its terms (CC BY 4.0, © European Union).
- [ ] AC-23: Given `scripts/fetch-codelists`, when an author runs it by hand, then it downloads the listed exports, reports for each whether its SHA-256 equals the recorded one and which items were added, removed or changed in status; it is never run by `verify` or CI.

**Through the engine**
- [ ] AC-24: Given the engine harness, the TN snapshots and synthetic TN Road fixtures, then:
  - a fixture whose `formOfWay`, `formOfRoadNode`, `surfaceCategory`, `direction` and `restriction` codes are all valid gives `completed` with value `1`;
  - the same fixture with one misspelled `formOfWay` code among ten gives `0.9` and one group with the unmasked code;
  - a fixture with one `surfaceCategory` void (`nilReason="unknown"`) gives the same value with `voidValues` absent and a lower value with `voidValues` `invalid`;
  - a fixture with a `formOfWay` code from the RoadSurfaceCategoryValue list gives `CODE_NOT_IN_CODELIST`;
  - a binding to a feature type that does not occur gives `inapplicable`;
  - an artifact directory without a bound snapshot gives `error` with `CODELIST_UNAVAILABLE`;
  - a data snapshot with a malformed GML file gives `inconclusive` with the limitation `FILE_NOT_ASSESSABLE`.
- [ ] AC-25: Given PROJ-4's generated dataset of 100,000 road links, with coded properties added to the generator where it lacks them, when the check measures it with five bindings in a separate JVM with a maximum heap of 256 MiB, then it completes, and the test report records the heap used and the time taken (scaled proof; PROJ-10 proves the design target).
- [ ] AC-26: Given `./mvnw -B verify` on Java 21 and 25, then all tests of this feature run in it, every check in `.factory/setup.json` is green, the coverage gates hold and forbidden-apis finds no network or process API in the main code.

## Edge Cases
- EC-1: A bound property that carries both an `xlink:href` and `nilReason` (not void per PROJ-4) → its `href` is the coded value.
- EC-2: The same code in different spellings (`http` vs `https`, a trailing `/`, other case) → each is its own invalid group under `CODE_NOT_IN_CODELIST`.
- EC-3: Two bindings name the same property with disjoint `featureTypes` (e.g. `direction` in `tn:TrafficFlowDirection` and in `tn-ro:SpeedLimit` bound to the same list) → allowed; each property counts once.
- EC-4: A snapshot whose `containeditems` is empty → every code is `CODE_NOT_IN_CODELIST` (or `CODE_EXTENSION` for an extensible list).
- EC-5: A snapshot with an item whose status is `invalid` or `submitted` → a code matching it is `CODE_NOT_IN_CODELIST`.
- EC-6: A hostile file with millions of distinct codes → each distinct code is a group until `maxErrorGroups`; the rest is counted in `groupsOmitted`; memory stays bounded.
- EC-7: A file with `NOT_GML_32` (e.g. a metadata record) next to valid GML files → counted in the evidence, not an error; the measurement covers the GML files.
- EC-8: The deadline passes during reading → reading stops (PROJ-4) and the OFE records `CHECK_TIMEOUT`.
- EC-9: A code with surrounding whitespace in the `href` → trimmed before comparison (PROJ-4 delivers it as written).

## Technical Requirements (optional)
- Reading through PROJ-4's reader (one reading pass); no new runtime library; JSON through off-core.
- Snapshots and their parsed form live only inside one `execute` call (`docs/stack.md`).
- `artifacts/**` stays byte-exact (`.gitattributes`); the TN fixtures are shared with PROJ-5, PROJ-7 and PROJ-8.

## Open Questions
- [ ] _none_

## Product Decisions
- A measurement (share of valid coded values, 0 to 1, truncated to 12 decimals as off-engine's attribute completeness), not a test, so that each profile sets its own threshold; one statement may bind several properties, and profiles that want per-property thresholds use one statement per binding (2026-12-07).
- No counted coded value gives `inapplicable`, not a value (2026-12-07).
- A binding names the property by namespace and local name, optionally restricted to feature types, and the code is the property's `xlink:href`, compared exactly; a bound property without `href` and not void is invalid (`CODE_NOT_A_REFERENCE`); absent properties are not counted (2026-12-07).
- Snapshots are the registry's own Re3gistry JSON exports, unchanged; statuses and extensibility are read from the last path segment; only `valid` items count as valid, `retired` and `superseded` codes are invalid but grouped separately (2026-12-07).
- Extensible codelists: `extensionValues` (`invalid` by default, `valid` or `excluded`), `narrower` treated like `open` (2026-12-07).
- Void values: `voidValues` (`excluded` by default, `invalid` or `valid`), always reported under `CODE_VOID` with the `nilReason` (2026-12-07).
- Any file not read completely gives no value (`inconclusive`), because the codes in the unread part are unknown; files without GML 3.2 content are only counted (2026-12-07). Statuses and limitations follow the design system's rule "Why a check cannot tell", decided on PROJ-5 (#14): `error` when the check could not run, `inconclusive` when it ran but could not decide, the code as the single limitation line (2026-12-07).
- Exception to the masking rule of the design system: an offending code stays unmasked when it is a plain absolute `http`, `https` or `urn` URI of at most 256 characters without whitespace, user information, query or fragment, because a code is a reference to a public vocabulary and the most useful information for the producer; all other values stay masked (2026-12-07).
- Vendored snapshots: all eleven codelists referenced by TN Road 4.0 and TN common 4.0 properties. TN Road 4.0's functional road class is an XSD enumeration, not a codelist, and is covered by PROJ-5; the briefing's example list is corrected (2026-12-07).
- The codelists' terms are recorded as CC BY 4.0, © European Union: the Publications Office's terms for its technical publications (parts that count as metadata are under CC0 1.0, which the attribution also meets). AC-22 changed from "terms not yet confirmed" accordingly (2026-12-09).
