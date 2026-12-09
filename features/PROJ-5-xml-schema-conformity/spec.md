# PROJ-5: XML Schema Conformity with a Pinned Schema Bundle

**Status:** Planned
**Created:** 2026-12-07

## Dependencies
- PROJ-3 (Plug-in wiring): plug-in JAR, manifest consistency, definition pins, engine harness
- PROJ-4 (GML reading): file selection, file outcomes, hardening, limits and reading-problem codes, which this check reuses

## User Stories
- As an issuer, I want to state in a signed OFF report whether every GML file of a snapshot is valid against a pinned XML Schema set, so that consumers can rely on schema conformity without re-validating the data themselves.
- As a profile author, I want to pin the exact schema files (one bundle, by digest) and the schemas validation starts from, so that two assessments of the same data always validate against the same schemas, whatever the schema servers serve today.
- As a data producer reading the evidence, I want identical errors grouped with their count and their occurrences (file, line, column and a path anchored at a `gml:id`), so that I can find and fix them even after my data has been regenerated or reformatted.
- As an operator, I want a broken bundle or a refused file reported as "cannot tell", never as a failure of the data, and nothing ever fetched, so that reports stay honest and the check stays safe.

## Out of Scope
- Anything INSPIRE-specific in the definition: it is generic; INSPIRE comes in only through the parameters and the pinned bundle
- INSPIRE rules beyond XML Schema validity: codelist values (PROJ-6), references (PROJ-7), geometry (PROJ-8), INSPIRE encoding rules that XSD cannot express
- XML Schema 1.1, Schematron, DTD validation
- Reading or resolving `xsi:schemaLocation` or any schema location in the data
- The correspondence with the INSPIRE abstract test suite and the INSPIRE Reference Validator: documented in the example profile (PROJ-9) and the README (PROJ-11)
- The full-size performance run (PROJ-10); releasing the bundle in the artifacts archive (PROJ-12); publishing the definition and the bundle to the OFC (PROJ-13)

## Acceptance Criteria

**Definition and registration**
- [ ] AC-1: Given the main JAR, then it contains the definition document `definitions/xml-schema-conformity-1.0.json`: a valid OFF 0.3 `AssertionDefinition` (validated with off-core) with `id` `https://open-fitness-framework.org/defs/xml-schema-conformity/1.0`, `kind` `test`, and a `parameterSchema` that allows exactly two members, both required: `schema` (an `ArtifactRef`: `id` and a SHA-256 `digest`) and `entrySchemas` (a non-empty array of unique absolute `http` or `https` URIs); `additionalProperties` is `false` at every level. The document does not mention INSPIRE.
- [ ] AC-2: Given the definition's `interpretation`, then it states, in the order of `docs/design-system.md`: the input (file selection, file outcomes, hardening and limits of PROJ-4, with the four limit values); the bundle layout and how imports are resolved; that XML Schema 1.0 is used; the outcome rules (AC-9); how warnings count; the evidence format with the check configuration members and their defaults; and what the definition does not say (no statement beyond XML Schema validity).
- [ ] AC-3: Given the main JAR, then the check `https://open-fitness-framework.org/ofe/checks/xml-schema-conformity` is in the service file and the plug-in manifest with this definition, the definition's `ArtifactRef` is in the pin list, PROJ-3's content, consistency and pin tests pass, and the engine harness registers the check from the packaged JAR.

**Bundle**
- [ ] AC-4: Given the `schema` artifact, then it is read as a ZIP whose entries are schema files at the path of the URL they are published at, without the scheme (`<host>/<path>`, e.g. `schemas.opengis.net/gml/3.2.1/gml.xsd`). Every entry schema of `entrySchemas`, and every `import` and `include` of every loaded schema, is resolved by its URL (a relative location against the URL of the schema that contains it), with `http` and `https` leading to the same entry, and is looked up only in the bundle. An `import` without `schemaLocation` is accepted only if another schema of the set declares that namespace.
- [ ] AC-5: Given data files whose `xsi:schemaLocation` and `xsi:noNamespaceSchemaLocation` point to a local HTTP endpoint and a local file the test controls, when the check runs, then neither is accessed; the bundle bytes from `context.artifact(ref)` are the only source of schemas.
- [ ] AC-6: Given the bundle is not available (`context.artifact` returns nothing), then the result is `earl:cantTell` with reason `SCHEMA_BUNDLE_UNAVAILABLE`. Given the bundle is not a ZIP, an entry schema or an imported or included schema is missing from it, or the schema set does not compile (including XML Schema 1.1 constructs and the validator's security limits), then the result is `earl:cantTell` with reason `SCHEMA_BUNDLE_INVALID`. In both cases no data file is validated and the evidence (AC-14) names the problem and, where there is one, the URL or ZIP entry concerned.
- [ ] AC-7: Given a ZIP with an entry name that is absolute, contains `..` or a backslash, or appears twice, or with more than 10,000 entries, or whose entries uncompress to more than 256 MiB in total, then it is `SCHEMA_BUNDLE_INVALID`; reading stops at the limit and nothing is extracted to disk.

**Validation and outcome**
- [ ] AC-8: Given a snapshot, then the check uses PROJ-4's file selection, order, file outcomes, hardening, limits and file-level reading-problem codes, and validates every file that is well-formed XML against the compiled schema set, including files with the outcome `NOT_GML_32`. Object-level problems (invalid or duplicate `gml:id`) are reported through the validator's own constraints, not as PROJ-4 codes.
- [ ] AC-9: Given the bundle compiles, then the outcome follows this precedence:
  1. `earl:inapplicable` if the snapshot has no files;
  2. `earl:failed` if at least one file has at least one validation error or is not well-formed XML (`XML_NOT_WELL_FORMED`, `ENCODING_ERROR`), even if other files could not be assessed;
  3. `earl:cantTell` with reason `FILE_NOT_ASSESSABLE` if no file failed but at least one could not be assessed (`DTD_NOT_ALLOWED`, `LIMIT_EXCEEDED`, `FILE_UNREADABLE`);
  4. `earl:passed` otherwise.
- [ ] AC-10: Given a file with validation errors, then validation continues to the end of the file and every error is counted; only a well-formedness or encoding error stops the validation of that file.
- [ ] AC-11: Given validator warnings, then they are counted in the evidence and never change the outcome.
- [ ] AC-12: Given a valid TN Road file whose root is `wfs:FeatureCollection`, when `entrySchemas` contains the TN Road schema and the WFS 2.0 schema, then it passes; when `entrySchemas` contains only the TN Road schema, then it fails because the root element has no declaration.

**Evidence** (the evidence rule of `docs/design-system.md`)
- [ ] AC-13: Given any run that reached `execute` with valid parameters, then it produces exactly one JSON evidence file (`application/json`, role `LOG`), also when the bundle is unusable.
- [ ] AC-14: Given the evidence file, then it contains: the definition id; the bundle's `ArtifactRef` and the `entrySchemas` as given; the bundle problem with its code and URL or entry, if any; the counts (files, valid, invalid, not assessable, errors, warnings, groups, `groupsOmitted`, `truncated`); one line per file (snapshot-relative path, outcome `valid`, `invalid` or `notAssessable`, errors, warnings); a `namespaces` map from the prefixes used in paths to their namespace URIs; and the error groups (AC-15).
- [ ] AC-15: Given errors, then identical errors form one group, keyed by the constraint and the masked message. A schema error's constraint is the XML Schema constraint identifier (e.g. `cvc-complex-type.2.4.a`); a file problem's constraint is its PROJ-4 code with a fixed English message. Each group has the constraint, the masked message, the exact number of occurrences, the number of files it occurs in, and its listed occurrences, each with file, line, column and path. Groups are listed in the order of their first occurrence (file, line, column).
- [ ] AC-16: Given a validator message, then every value taken from the data (element text, attribute value) is replaced by the placeholder `{value}`, while element, attribute and type names and values that come from the schema (patterns, enumeration values, facet values) are kept. A test plants distinctive values in invalid element text and attribute values and finds none of them in the evidence bytes.
- [ ] AC-17: Given the same run under the JVM default locales `en-US` and `de-DE`, then the evidence bytes are identical and every message is in English.
- [ ] AC-18: Given an occurrence, then its path starts at the nearest enclosing element with a valid `gml:id`, written as `<prefix:name>[@gml:id='<id>']`, followed by the element names down to the failed element (or the element carrying the failed attribute), with a 1-based position index only where siblings of the same name exist; without such an enclosing element, the path is positional from the root. Prefixes are those of the document. The path of the same error is unchanged when members are reordered, whitespace or line breaks change, or other members are added.
- [ ] AC-19: Given the statement's check configuration, then `maxErrorGroups` (default 100) limits the listed groups and `maxOccurrencesPerGroup` (default 100) the listed occurrences per group; both are integers from 1 to 10,000. Further distinct errors are counted in `groupsOmitted` and further occurrences only in their group's count; `truncated` is `true` if anything was left out; totals stay exact. A configuration with another member or an invalid value gives `earl:cantTell` with reason `CHECK_CONFIGURATION_INVALID`, naming the member in the evidence.
- [ ] AC-20: Given the evidence, then it never contains a validator message before masking, an element or attribute value from the data, or any part of a schema; and the same snapshot, bundle, parameters and check configuration give identical evidence bytes.

**TN Road schema bundle**
- [ ] AC-21: Given `artifacts/`, then it contains the TN Road schema bundle: a ZIP with the transitive closure of the imports and includes of `https://inspire.ec.europa.eu/schemas/tn-ro/4.0/RoadTransportNetwork.xsd` and `http://schemas.opengis.net/wfs/2.0/wfs.xsd`, each file unmodified as served at its URL on the retrieval date, in the layout of AC-4, with entries sorted and fixed timestamps so that the same files always give the same digest.
- [ ] AC-22: Given the bundle, then a file list next to it records, for every schema file, its URL, the retrieval date and its SHA-256, and a test checks every ZIP entry against that list.
- [ ] AC-23: Given `artifacts/artifacts.json` (the OFE's index format: `id`, `digest`, `path`), then it lists the bundle with the id `https://open-fitness-framework.org/artifacts/inspire-tn-ro-4.0-schemas/<retrieval date as YYYY-MM-DD>` and its digest, and the engine harness resolves it from that directory.
- [ ] AC-24: Given the bundle and both entry schemas, when the check runs through the engine harness without network access, then the schema set compiles: the closure is complete.
- [ ] AC-25: Given `NOTICE` in the repository root, then it lists each group of vendored files with its source, terms and retrieval date: INSPIRE schemas (EU, CC BY 4.0 under Decision 2011/833/EU), OGC schemas (GML, WFS, FES, OWS: OGC Software License), ISO 19139 schemas (© ISO, all rights reserved; redistributed unmodified only as required to implement the standard, and not offered as a schema location for others), W3C `xlink.xsd` (W3C Document License); it notes that the GML 3.2.1 location served the GML 3.2.2 corrigendum on the retrieval date.
- [ ] AC-26: Given `scripts/build-schema-bundle`, when an author runs it by hand, then it downloads the closure of the entry schemas, builds the ZIP as in AC-21 and reports whether its digest equals the committed one, naming every file whose bytes changed by URL. It is never run by `verify` or CI.

**Through the engine**
- [ ] AC-27: Given the engine harness, the TN Road bundle with both entry schemas and synthetic TN Road fixtures in `src/test/resources/fixtures/`, then: a valid single file passes; the same data split over several files passes; a file with one schema error fails with exactly that group in the evidence; a file with a `DOCTYPE` and no other problem gives `earl:cantTell` with `FILE_NOT_ASSESSABLE`; an empty directory snapshot gives `earl:inapplicable`; an artifact directory without the bundle gives `earl:cantTell` with `SCHEMA_BUNDLE_UNAVAILABLE`.
- [ ] AC-28: Given PROJ-4's generated dataset of 100,000 road links, when it is validated with the TN Road bundle in a separate JVM with a maximum heap of 512 MiB, then it completes without running out of memory, and the test report records the heap used and the time taken. (Scaled proof; PROJ-10 proves the design target within the OFE's default deadline and 2 GiB.)
- [ ] AC-29: Given `./mvnw -B verify` on Java 21 and 25, then all tests of this feature run in it, every check in `.factory/setup.json` is green, the coverage gates hold and forbidden-apis finds no network or process API in the main code.

## Edge Cases
- EC-1: `entrySchemas` names a URL that is not in the bundle → `SCHEMA_BUNDLE_INVALID`, naming the URL.
- EC-2: A data file uses an element from a namespace the schema set does not declare → a validation error (no declaration found) → `earl:failed`.
- EC-3: `xsi:type` names a type the schema set does not contain → a validation error.
- EC-4: The same `gml:id` twice in one file → the validator's ID uniqueness error, counted like any other error (AC-8).
- EC-5: The bundle contains extra files that no schema imports → ignored.
- EC-6: The same entry schemas in a different order → the same outcome; the evidence lists `entrySchemas` as given.
- EC-7: One huge file with millions of identical errors → one group with the exact count and the first `maxOccurrencesPerGroup` occurrences; memory stays bounded.
- EC-8: A hostile file that produces very many distinct messages (e.g. distinct element names) → only the first `maxErrorGroups` groups are kept and listed, all others are counted in `groupsOmitted`; memory stays bounded.
- EC-9: A validator message that contains no data value (e.g. a missing required element) → kept unchanged.
- EC-10: The OFE's deadline passes while a large file is validated → validation stops (PROJ-4's interruption rule) and the OFE records `CHECK_TIMEOUT`.
- EC-11: An error on the element whose own `gml:id` is invalid → the path anchors at the next enclosing element with a valid `gml:id`, or is positional from the root.
- EC-12: A file problem and validation errors in the same file (e.g. a limit exceeded after some errors) → the file is `invalid` (errors win, AC-9), both the errors and the file problem are listed.

## Technical Requirements (optional)
- XML Schema validation with the JDK (`javax.xml.validation`), hardened as in `docs/stack.md`; no new runtime library.
- The compiled schema set lives only inside one `execute` call (`docs/stack.md`).
- Fixtures are small synthetic TN Road files in `src/test/resources/fixtures/`, shared with PROJ-6 to PROJ-8 where they fit; the large dataset comes from PROJ-4's generator at test time.
- `artifacts/**` stays byte-exact (`.gitattributes`).

## Open Questions
- [ ] _none_

## Product Decisions
- The bundle is one ZIP laid out by the schemas' URLs without the scheme, and `entrySchemas` says where validation starts; an XML catalog or a descriptor of our own was rejected because it can disagree with the contents (2026-12-07).
- Outcome precedence: an unusable bundle gives `earl:cantTell` (the profile's problem, never the data's); no files gives `earl:inapplicable`; any validation error or non-well-formed file gives `earl:failed`, even if other files could not be assessed; files refused for safety, over a limit or unreadable give `earl:cantTell`; warnings never count (2026-12-07).
- Evidence keeps the validator's messages with data values masked as `{value}`, adds a `gml:id`-anchored path next to line and column, and groups identical errors with their occurrences, because grouped, path-anchored findings survive regenerated or reformatted data and are easier to act on (2026-12-07).
- The caps (`maxErrorGroups`, `maxOccurrencesPerGroup`, default 100 each) are check configuration, not parameters, because they change only the evidence, never the outcome. Groups are kept in order of first occurrence so that memory stays bounded and output deterministic, even for hostile files (2026-12-07).
- This grouped evidence becomes the design system's rule for all four checks (2026-12-07).
- The TN Road bundle is the closure of `RoadTransportNetwork.xsd` 4.0 and WFS 2.0 `wfs.xsd`, retrieved unmodified from the import URLs; its id carries the retrieval date because upstream files can change under the same URL (2026-12-07).
- The correspondence with the INSPIRE abstract test suite and the Reference Validator is documented in the example profile and the README, not in the generic definition (2026-12-07).
- The ISO 19139 schemas' terms are recorded as they are: ISO's copyright, all rights reserved, with the exception in ISO's copyright notice for what is required in the context of implementing the standard. The bundle redistributes them unmodified for offline validation only, never as a schema location for others; ISO is not asked. AC-25 changed from "terms not yet confirmed" accordingly (2026-12-09).
