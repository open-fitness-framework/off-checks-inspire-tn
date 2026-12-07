# PROJ-7: Reference Resolution Across the Files of a Snapshot

**Status:** Planned
**Created:** 2026-12-07

## Dependencies
- PROJ-3 (Plug-in wiring): plug-in JAR, manifest consistency, definition pins, engine harness
- PROJ-4 (GML reading): files and outcomes, objects and lookups by `gml:id` and identifier, composite identifier rules, references with their forms, void properties
- PROJ-5 (XML schema conformity): the grouped evidence as first built, the TN Road fixtures; the result-reason rule of `docs/design-system.md`

## User Stories
- As an issuer, I want to report whether every reference that points into a dataset resolves to an object of the right type in the snapshot, also across files, so that consumers can trust the network's link–node structure and the network references of its properties.
- As a profile author, I want to say which properties are references, which target types they must reach, how `#id` references are scoped, and which URIs are the dataset's own, so that one generic definition fits single-file, split and URI-referenced datasets.
- As a data producer reading the evidence, I want broken references grouped by property and cause, with every broken target listed, so that I can fix them even after the data has been regenerated.
- As an operator, I want references outside the snapshot counted but never fetched or failed, and unread files never turned into false failures, so that the report stays honest.

## Out of Scope
- Anything INSPIRE-specific in the definition: it is generic; INSPIRE comes in only through the parameters
- Fetching or following references outside the snapshot; checking them in any way beyond counting
- Codelist values (PROJ-6); geometry and topology (PROJ-8, which reuses this feature's resolution rules)
- Normalizing URIs (`http`/`https`, trailing slashes, case) or resolving `xml:base`
- References in attributes other than `xlink:href`, or in element text
- Checking reverse relations or multiplicities (e.g. that every node is used by a link)
- The correspondence with the INSPIRE abstract test suite and the Reference Validator: documented in the example profile (PROJ-9) and the README (PROJ-11)
- The full-size performance run (PROJ-10)

## Acceptance Criteria

**Definition and registration**
- [ ] AC-1: Given the main JAR, then it contains `definitions/xml-reference-resolution-1.0.json`: a valid OFF 0.3 `AssertionDefinition` (validated with off-core) with `id` `https://open-fitness-framework.org/defs/xml-reference-resolution/1.0` and `kind` `test`. The document does not mention INSPIRE.
- [ ] AC-2: Given the `parameterSchema`, then it allows exactly these members, `additionalProperties` being `false` at every level:
  - `properties` (required): a non-empty array of objects with `property` (an element name: `namespace` and `localName`), optionally `featureTypes` and optionally `targetTypes` (non-empty arrays of element names);
  - `fragmentScope` (optional): `file` (default) or `snapshot`;
  - `internalUriPrefixes` (optional): a non-empty array of unique absolute `http`, `https` or `urn` URIs;
  - `identifierRules` (optional): a non-empty array of objects with `property` (an element name), `parts` (a non-empty array of element names) and `template` (a string with `{localName}` placeholders).
- [ ] AC-3: Given the definition's `interpretation`, then it states, in the order of `docs/design-system.md`: the input (PROJ-4's file rules and limits); which references are checked; the four classes of AC-6; how each reference form resolves, with the defaults; the identifier rules; the outcome rules; the evidence with the caps and the unmasked-target rule; and what the definition does not say.
- [ ] AC-4: Given the main JAR, then the check `https://open-fitness-framework.org/ofe/checks/xml-reference-resolution` is in the service file and the plug-in manifest with this definition, the definition is in the pin list, PROJ-3's tests pass, and the engine harness registers it next to the other checks.

**Which references are checked**
- [ ] AC-5: Given an entry of `properties`, then every `xlink:href` (PROJ-4) on an element with that `property` name is checked; with `featureTypes`, only those whose nearest enclosing object has one of these element names. Every other `xlink:href` is ignored. A void property (PROJ-4) with that name is not a reference and is only counted.

**Classes and resolution**
- [ ] AC-6: Given a checked reference, then it is exactly one of: **resolved** (it points into the snapshot and reaches exactly one object of an allowed type), **unresolved** (it points into the snapshot and does not), **external** (it points outside the snapshot) or **invalid** (PROJ-4 form `INVALID`, code `INVALID_REFERENCE`).
- [ ] AC-7: Given a reference `#id` (`LOCAL_FRAGMENT`), then with `fragmentScope` `file` only objects in the same file count; with `snapshot`, the same file is searched first and, if the id is not there, every file of the snapshot.
- [ ] AC-8: Given a reference `path#id` (`FILE_FRAGMENT`), then only objects in the resolved file count; if that file is not one of the snapshot's files, it is unresolved with `TARGET_FILE_NOT_IN_SNAPSHOT`. Given a reference `path` without fragment (`FILE`), it is unresolved with `NO_FRAGMENT`. Given a relative reference that leaves the snapshot (`OUTSIDE_SNAPSHOT`), it is external.
- [ ] AC-9: Given an absolute reference (`ABSOLUTE` or `ABSOLUTE_FRAGMENT`), then it is internal if its value starts with one of `internalUriPrefixes` (exact string comparison) and external otherwise; without `internalUriPrefixes` every absolute reference is external.
- [ ] AC-10: Given an internal absolute reference, then its whole value is looked up among the identifiers (every `gml:identifier` value, and the identifiers formed by `identifierRules`); with a fragment and no identifier match, its fragment is then looked up as a `gml:id` in every file of the snapshot. Values are compared exactly (no case folding, no `http`/`https` equivalence, no trailing-slash tolerance).
- [ ] AC-11: Given an identifier rule, then it indexes, for every object with `property` as a direct child, the identifier formed by the `template`, each `{localName}` replaced by the trimmed text of the first element of that name inside the property (PROJ-4); a placeholder that names no part, or two parts with the same local name, is `CHECK_PARAMETERS_INVALID`. Example: property `base:inspireId`, parts `base:namespace` and `base:localId`, template `{namespace}/{localId}`.
- [ ] AC-12: Given the lookup of a reference pointing into the snapshot, then: no object found is `TARGET_NOT_FOUND`; more than one object found is `AMBIGUOUS_TARGET`; one object found whose element name is not in the entry's `targetTypes` is `WRONG_TARGET_TYPE`; otherwise it is resolved.

**Outcome** (the result-reason rule of `docs/design-system.md`)
- [ ] AC-13: Given unread input, then a `TARGET_NOT_FOUND` is **definite** only if the target could not lie in a file that was not read completely (PROJ-4 outcome `NOT_READ` or `INCOMPLETE`): a `FILE_FRAGMENT` to a completely read file, or a `LOCAL_FRAGMENT` with `fragmentScope` `file` in a completely read file. Any other `TARGET_NOT_FOUND` while some file was not read completely is counted as `TARGET_NOT_ASSESSABLE` and is not a failure. `AMBIGUOUS_TARGET`, `WRONG_TARGET_TYPE`, `TARGET_FILE_NOT_IN_SNAPSHOT`, `NO_FRAGMENT` and `INVALID_REFERENCE` are always definite.
- [ ] AC-14: Given the classes, then the outcome follows this precedence:
  1. `earl:cantTell` with reason `EXECUTION_ERROR` and the limitation `CHECK_PARAMETERS_INVALID` (two entries for the same property with overlapping `featureTypes`, or both without; an invalid identifier rule) or `CHECK_CONFIGURATION_INVALID`;
  2. `earl:failed` if at least one checked reference is definitely unresolved or invalid;
  3. `earl:cantTell` with reason `INCONCLUSIVE` and the limitation `FILE_NOT_ASSESSABLE` if some file was not read completely;
  4. `earl:inapplicable` if there is no checked reference;
  5. `earl:passed` otherwise: every checked reference is resolved or external.

**Evidence** (the evidence rule of `docs/design-system.md`)
- [ ] AC-15: Given any run that reached `execute`, then it produces exactly one JSON evidence file (`application/json`, role `LOG`) with: the definition id; the effective parameters (`fragmentScope`, `internalUriPrefixes`, `identifierRules`); per entry of `properties` the counts of checked, resolved, unresolved per code, not assessable, external (per PROJ-4 form), invalid and void references; the identifier counts (objects with identifiers, identifiers held by several objects, rule parts missing per rule); the file lines with PROJ-4 outcomes; the totals; the `namespaces` map; and the groups.
- [ ] AC-16: Given findings, then a group's key is the code and a message that names the property and, where relevant, the allowed and found target types, never the target itself (e.g. "`net:startNode`: target not found", "`net:endNode`: target is a `tn-ro:RoadLink`, expected `tn-ro:RoadNode`"); groups are in order of first occurrence and capped by `maxErrorGroups`; occurrences are capped by `maxOccurrencesPerGroup`.
- [ ] AC-17: Given an occurrence, then besides file, line, column and path it has `target`: the reference as written, unmasked if it is a fragment reference whose fragment is a valid NCName (optionally after a relative path of letters, digits, `.`, `-`, `_` and `/`), or a plain absolute `http`, `https` or `urn` URI of at most 256 characters without whitespace, user information or query, optionally with an NCName fragment; masked as `{value}` otherwise. A test plants a target with a query string, one with user information, one of 300 characters and one with a space, and finds none of them in the evidence bytes.
- [ ] AC-18: Given external references, then they are not findings; they appear only in the counts per property and per form.
- [ ] AC-19: Given the same snapshot, parameters and check configuration, then the evidence bytes are identical, also under the JVM default locales `en-US` and `de-DE`.

**Shared resolution**
- [ ] AC-20: Given the resolution rules of AC-7 to AC-13, then they are available to other checks of the plug-in with the same parameters, so that PROJ-8 resolves start and end nodes exactly as this check does.

**Through the engine**
- [ ] AC-21: Given the engine harness and synthetic TN Road fixtures (shared with PROJ-5 and PROJ-6), with `properties` for `net:startNode` and `net:endNode` (target `tn-ro:RoadNode`) and `net:element` (targets `tn-ro:RoadLink` and `tn-ro:RoadNode`), then:
  - the valid single-file fixture passes;
  - a fixture with one `net:startNode` pointing to a missing node fails with one group `TARGET_NOT_FOUND` and that target listed;
  - a fixture with one `net:endNode` pointing to a road link fails with `WRONG_TARGET_TYPE`;
  - the valid data split into links and nodes files with `#id` references fails with `fragmentScope` `file` and passes with `snapshot`;
  - the same data with references by `inspireId` URIs passes with the matching `internalUriPrefixes` and identifier rule, fails with `TARGET_NOT_FOUND` for one misspelled URI, and passes with every reference external when `internalUriPrefixes` is absent (the evidence then shows them as external);
  - `properties` naming a property that does not occur gives `earl:inapplicable`;
  - a split snapshot whose nodes file is malformed gives `earl:cantTell` with `INCONCLUSIVE` and `FILE_NOT_ASSESSABLE`, not `earl:failed`.
- [ ] AC-22: Given PROJ-4's generated dataset of 100,000 road links with their node references, split over several files, when the check runs with `fragmentScope` `snapshot` in a separate JVM with a maximum heap of 256 MiB, then it completes, and the test report records the heap used and the time taken (scaled proof; PROJ-10 proves the design target).
- [ ] AC-23: Given `./mvnw -B verify` on Java 21 and 25, then all tests of this feature run in it, every check in `.factory/setup.json` is green, the coverage gates hold and forbidden-apis finds no network or process API in the main code.

## Edge Cases
- EC-1: A reference whose target is a nested object (e.g. a geometry with a `gml:id`) → it resolves if its element name is allowed by `targetTypes`, otherwise `WRONG_TARGET_TYPE`; without `targetTypes`, any object counts.
- EC-2: A reference to an object in a file that was read only partly, where the object lies in the part that was read → resolved.
- EC-3: An internal absolute reference that matches an identifier and, by its fragment, a different `gml:id` → the identifier match decides (AC-10).
- EC-4: Two objects share an identifier from an identifier rule → a reference to it is `AMBIGUOUS_TARGET`.
- EC-5: A reference to the referencing object itself → resolved if the type is allowed.
- EC-6: The same property in two entries with disjoint `featureTypes` (e.g. `net:element` bound separately for two feature types) → allowed; each reference is checked once.
- EC-7: An `xlink:href` with surrounding whitespace → classified and resolved after trimming (PROJ-4); `target` in the evidence shows it as written.
- EC-8: A snapshot with millions of dangling references → one group per property and code, exact counts, the first `maxOccurrencesPerGroup` targets listed; memory stays bounded.
- EC-9: `internalUriPrefixes` contains a prefix of another entry → allowed; a reference is internal if it starts with any of them.
- EC-10: The deadline passes during reading → reading stops (PROJ-4) and the OFE records `CHECK_TIMEOUT`.

## Technical Requirements (optional)
- Reading and lookups through PROJ-4's `GmlReader` and `GmlSnapshot`; identifier rules through PROJ-4's `IdentifierRule`; no new runtime library.
- The index lives only inside one `execute` call (`docs/stack.md`).
- The TN Road fixtures are shared with PROJ-5, PROJ-6 and PROJ-8.

## Open Questions
- [ ] _none_

## Product Decisions
- A test, not a measurement: a reference resolves or it does not, and one dangling link already breaks the network; counts are in the evidence (2026-12-07).
- References are resolved, unresolved, external or invalid; external references are counted and never fail, because they cannot be checked without the network (2026-12-07).
- Only references on properties the profile lists are checked, optionally restricted by the nearest enclosing object's type (network references sit several levels deep) and by the target's type (`WRONG_TARGET_TYPE` catches a node reference that reaches a link) (2026-12-07).
- `#id` references default to the referencing file (`fragmentScope` `file`, the XML rule); split datasets switch to `snapshot`, which the report shows in its parameters. A relative reference to a file outside the snapshot's files is unresolved, a document reference without fragment is unresolved, a path that leaves the snapshot is external (2026-12-07).
- Absolute references are internal only if they start with one of the profile's `internalUriPrefixes`, and resolve by exact identifier match (`gml:identifier`, `identifierRules`) and, with a fragment, by `gml:id`; without prefixes they are all external and the evidence shows it (2026-12-07).
- A `TARGET_NOT_FOUND` that could be explained by a file not read completely is not a failure but `TARGET_NOT_ASSESSABLE`, so that unread files never cause false failures (2026-12-07).
- Evidence groups broken references by property and code; each occurrence lists its target, unmasked when it is an NCName fragment reference or a plain absolute URI, because the target is what the producer needs and is an identifier, not a description (2026-12-07).
- The resolution rules are shared with PROJ-8 (2026-12-07).
