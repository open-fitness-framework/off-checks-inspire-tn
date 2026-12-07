# PROJ-4: GML Reading: Snapshot Files, Hardened Parsing, Object Index and References

**Status:** Planned
**Created:** 2026-12-07

## Dependencies
- PROJ-3 (Plug-in wiring): the build, the test support and the rule that the main JAR carries no check yet

## User Stories
- As the factory building PROJ-5 to PROJ-8, I want one shared reading layer that reads the GML files of a snapshot in a hardened, streaming way and gives me objects, identifiers, references and void properties with their locations, so that no check parses GML on its own and every check reports a broken file the same way.
- As an issuer or operator, I want hostile or broken files refused with a precise reading problem and nothing fetched, so that a check cannot be tricked into network access or memory exhaustion and the report says exactly which file could not be read.
- As a profile author, I want reading rules and limits that are the same for every check, so that two reports on the same data never disagree only because two checks read a file differently.

## Out of Scope
- Checks, definitions and evidence files (PROJ-5 to PROJ-8); this feature adds no check to the main JAR
- Deciding what a reading problem, a reference form, a duplicate or a void value means for a result: each check's definition decides (PROJ-5 to PROJ-8)
- Resolving references, deciding which forms count as internal, fetching anything (PROJ-7)
- The parameter shape of composite identifier rules (PROJ-7)
- Geometry: coordinates, `srsName`, dimension, `posList` parsing (PROJ-8)
- XML Schema validation (PROJ-5, which reuses this feature's file rules)
- Unpacking archives or compressed files
- GML versions other than 3.2 (e.g. GML 3.1.1)
- The full-size performance run with its time budget (PROJ-10)

## Acceptance Criteria

**Files and outcomes**
- [ ] AC-1: Given a single-file snapshot, when it is read, then exactly that file is read. Given a directory snapshot, when it is read, then exactly the files listed in `CheckContext.files()` are read, in ascending order of their snapshot-relative paths (Unicode code points, `/` as separator); a file in the directory that is not listed is never opened.
- [ ] AC-2: Given a listed file, when it is read, then it is read as XML whatever its name or extension, and it gets exactly one outcome:
  - `READ`: well-formed XML that uses the GML 3.2 namespace `http://www.opengis.net/gml/3.2` (at least one element or attribute in it), read completely;
  - `INCOMPLETE`: reading stopped at a reading problem after the root element had started; objects, identifiers, references and void properties found before it are kept and marked as coming from an incompletely read file;
  - `NOT_GML_32`: well-formed XML without any element or attribute in the GML 3.2 namespace; nothing from it is indexed or delivered;
  - `NOT_READ`: the file could not be read at all (reading problem before or at the root element); nothing from it is indexed or delivered.
- [ ] AC-3: Given any reading problem, then it has a stable code from this list, the snapshot-relative path of its file and, where known, a 1-based line and column: `FILE_UNREADABLE`, `XML_NOT_WELL_FORMED`, `ENCODING_ERROR`, `DTD_NOT_ALLOWED`, `LIMIT_EXCEEDED` (naming the limit), `NOT_GML_32`, `INVALID_GML_ID`, `DUPLICATE_GML_ID`. A file that is not XML at all (e.g. a ZIP archive or a text file) gets `XML_NOT_WELL_FORMED`.
- [ ] AC-4: Given a snapshot, then reading problems are reported in a deterministic order: by file path, line, column, code. No file is skipped without an outcome.

**Hardening**
- [ ] AC-5: Given a file with a `<!DOCTYPE …>` declaration (with or without an internal subset or an external identifier), when it is read, then its outcome is `NOT_READ` with `DTD_NOT_ALLOWED`, no entity is expanded and no external DTD is requested.
- [ ] AC-6: Given a file whose `xsi:schemaLocation`, `xsi:noNamespaceSchemaLocation` and an `xi:include href` point to a local HTTP endpoint and a local file outside the snapshot that the test controls, when the file is read, then neither is accessed, `xi:include` is read as an ordinary element and the outcome is `READ`.
- [ ] AC-7: Given files encoded in UTF-8 (with and without byte order mark), UTF-16 (with byte order mark) and ISO-8859-1 (declared in the XML declaration), when they are read, then each is `READ` with the same objects as its UTF-8 equivalent. Given bytes that cannot be decoded in the file's encoding, or an encoding the JDK does not support, then the reading problem is `ENCODING_ERROR` at the position where decoding failed (or at the start of the file).
- [ ] AC-8: Given a file that exceeds one of these limits, when it is read, then reading stops at that point with `LIMIT_EXCEEDED` naming the limit; a file exactly at a limit is read normally:

  | Limit | Value |
  |---|---|
  | element nesting depth | 100 |
  | attributes on one element | 100 |
  | length of an element name, attribute name or prefix | 1,000 characters |
  | length of one text node or one attribute value | 16 MiB (16,777,216 characters) |

- [ ] AC-9: Given a file of any size or with any number of objects, then no limit of the reader's own applies beyond AC-8; reading streams the file.

**Objects**
- [ ] AC-10: Given a read file, then every element (in any namespace) that carries a GML 3.2 `gml:id` is an object with: file, line and column of its start tag, element namespace and local name, its `gml:id`, whether it is a **member** (the root element itself, or a direct child of a property element that is a direct child of the root, as with `wfs:member`, `gml:featureMember`, `gml:featureMembers` or `base:member`) or **nested**, and for a nested object the `gml:id` of the nearest enclosing object.
- [ ] AC-11: Given a `gml:id` that is not a valid XML NCName (empty, starting with a digit, containing a space or a colon), then the reading problem is `INVALID_GML_ID` at its location, and the element is not indexed by that id; the file's outcome is unaffected.
- [ ] AC-12: Given the same `gml:id` on two or more elements of one file, then each occurrence after the first gets `DUPLICATE_GML_ID`, naming its own location and that of the first occurrence; all occurrences stay in the index.
- [ ] AC-13: Given the index, then a lookup by file and `gml:id` returns every object with that id in that file, and a lookup by `gml:id` alone returns every object with that id in any file, in file and document order; the index reports how many `gml:id`s occur in more than one file. The same id in two files is not a reading problem.

**Identifiers**
- [ ] AC-14: Given an object with a `gml:identifier` as a direct child, then it is indexed by that identifier as the pair of `codeSpace` (or none) and value, and by the value alone; lookups by either return every object that carries it.
- [ ] AC-15: Given a composite identifier rule supplied by the caller (a property element name, the names of the child elements it reads and a template that joins their values, for example property `base:inspireId`, children `base:namespace` and `base:localId`, template `{namespace}/{localId}`), when a snapshot is read with it, then every object that has that property as a direct child with all children the template needs is indexed by the joined identifier; an object whose property lacks a needed child gets no identifier from the rule and is counted per rule, not reported as a reading problem. Several rules may be supplied at once.
- [ ] AC-16: Given identifier values, then leading and trailing XML whitespace of element text is removed and they are otherwise compared exactly: no case folding and no URI normalization (`http://a/b` ≠ `https://a/b`, `http://a/b` ≠ `http://a/b/`).
- [ ] AC-17: Given two or more objects with the same identifier, then a lookup returns all of them, and the index reports how many identifiers are held by more than one object.

**References and void properties**
- [ ] AC-18: Given a read file, then every attribute `href` in the XLink namespace (`http://www.w3.org/1999/xlink`), on any element, is delivered as a reference with: file, line and column of its element, the element's namespace and local name, the nearest enclosing object and its `gml:id` (or none), the value exactly as written, and its form (AC-19). An `href` attribute without the XLink namespace is not a reference.
- [ ] AC-19: Given a reference, then its form is determined from its value after removing leading and trailing whitespace, as exactly one of:

  | Form | Rule | Example |
  |---|---|---|
  | `LOCAL_FRAGMENT` | only a non-empty fragment | `#RoadNode_17` |
  | `FILE_FRAGMENT` | relative path and non-empty fragment, resolving inside the snapshot | `nodes.gml#RoadNode_17` |
  | `FILE` | relative path without fragment (or with an empty one), resolving inside the snapshot | `nodes.gml` |
  | `OUTSIDE_SNAPSHOT` | relative path resolving outside the snapshot root | `../other.gml#a` |
  | `ABSOLUTE_FRAGMENT` | absolute URI with non-empty fragment | `https://data.example.org/tn.gml#RoadNode_17` |
  | `ABSOLUTE` | absolute URI without fragment, including URNs | `http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway`, `urn:x-example:node:17` |
  | `INVALID` | empty, only whitespace, a lone `#`, or not a URI reference (RFC 3986) | `#`, `http://a b` |

  Relative paths are resolved against the directory of the referencing file within the snapshot; for `FILE_FRAGMENT` and `FILE` the resolved snapshot-relative path is delivered, together with whether that path is one of the snapshot's listed files. Fragments are delivered as written, without percent-decoding.
- [ ] AC-20: Given any reference, when it is delivered, then the reader has not resolved it, opened any other file for it or accessed any network resource.
- [ ] AC-21: Given a property element with `xsi:nil="true"`, or an empty property element with a `nilReason` attribute, then it is delivered as a void property with: file, line and column, element namespace and local name, the nearest enclosing object and its `gml:id`, and the `nilReason` value (or none).
- [ ] AC-22: Given XLink attributes other than `href` (`xlink:title`, `xlink:role`, `xlink:type`, …), then they change nothing in what is delivered.

**Determinism, privacy, interruption**
- [ ] AC-23: Given the same snapshot and the same identifier rules, when it is read twice, then outcomes, objects, identifiers, references, void properties, counts and reading problems are identical and in the same order, independent of thread scheduling, locale and platform.
- [ ] AC-24: Given any reading problem or exception the reader produces, then its message contains no element text and no attribute value other than `gml:id` values, and never file content.
- [ ] AC-25: Given a large file being read, when the reading thread is interrupted (as the OFE does at a check's deadline), then reading stops within five seconds and the caller can tell an interruption from a reading problem.

**Budget**
- [ ] AC-26: Given a synthetic TN Road dataset produced by a generator in the tests, with 100,000 road links and their nodes and network properties (about 500,000 objects), split over several files, when the reader indexes it in a separate JVM with a maximum heap of 256 MiB, then it completes without running out of memory, and the test report records the number of objects, the heap used and the time taken. (This is the scaled proof of the budget: at the design target of 1 million links, about 5 million objects, the index needs at most 1 GiB of heap and one reading pass at most about 200 seconds; PROJ-10 proves the full size.)

**Build**
- [ ] AC-27: Given `./mvnw -B verify` on Java 21 and 25, then all tests of this feature run in it, every check in `.factory/setup.json` is green, the coverage gates hold for the new main code, and forbidden-apis finds no network or process API in it.
- [ ] AC-28: Given the main JAR after this feature, then it still contains no `Check` service file, no plug-in manifest and no definition (PROJ-3 AC-7), and the content, consistency and pin tests of PROJ-3 still pass.

## Edge Cases
- EC-1: An empty file (0 bytes) → `NOT_READ` with `XML_NOT_WELL_FORMED`.
- EC-2: A byte order mark that contradicts the encoding in the XML declaration → `NOT_READ` with `ENCODING_ERROR`.
- EC-3: A listed file that no longer exists or cannot be opened → `NOT_READ` with `FILE_UNREADABLE`; an I/O error in the middle of a file → `INCOMPLETE` with `FILE_UNREADABLE`.
- EC-4: A listed path that is a symbolic link or resolves outside the snapshot root → it is not followed; `NOT_READ` with `FILE_UNREADABLE`.
- EC-5: A GML 3.1.1 file (namespace `http://www.opengis.net/gml`) → `NOT_GML_32`. A file that mixes both namespaces → read as GML 3.2; elements with a GML 3.1.1 `gml:id` are not objects.
- EC-6: A well-formed file whose malformed part comes after its last object → `INCOMPLETE` with `XML_NOT_WELL_FORMED`; every object before it is kept and marked.
- EC-7: A feature encoded by value inside another feature's property → a nested object with the enclosing feature's `gml:id`; geometries with a `gml:id` are nested objects of their feature.
- EC-8: A reference on an element outside any object (e.g. on the root collection without `gml:id`) → delivered with no enclosing object.
- EC-9: An `xlink:href` with leading or trailing spaces → classified after removing them; the value is still delivered as written.
- EC-10: A relative reference in a single-file snapshot that names the file itself (`roads.gml#x`) → `FILE_FRAGMENT` resolving to the snapshot's own file, marked as listed.
- EC-11: Very many reading problems (e.g. a million invalid ids) → counts per code stay exact; at least the first 10,000 problems per code are kept with full location, chosen deterministically in the order of AC-4.
- EC-12: An object whose `gml:identifier` has no `codeSpace` → indexed with no code space and by value.
- EC-13: Two composite rules give the same identifier for one object → indexed once for that object.
- EC-14: A `nilReason` attribute on a property element that has content (not empty) → not a void property.

## Technical Requirements (optional)
- The reader uses the JDK's StAX and XML facilities only (`docs/stack.md`); no new runtime library.
- The reading code lives in `org.openfitnessframework.off.checks.inspire.tn.gml` (`docs/stack.md`) and is shared by PROJ-5 to PROJ-8.
- Test fixtures are small synthetic files in `src/test/resources/fixtures/` (kept byte-exact by `.gitattributes`); the large dataset of AC-26 is generated at test time, never committed.
- Tests that prove "no access" (AC-6) may open local test endpoints; the reader's main code may not.

## Open Questions
- [ ] _none_

## Product Decisions
- Every listed file is read as XML whatever its name, with exactly one outcome per file and nothing skipped silently; the issuer decides what is in the bound snapshot. Reading only `*.gml`/`*.xml` was rejected because a misnamed data file would go unassessed unnoticed (2026-12-07).
- The reader reports; each check's definition decides what a reading problem means for its result (2026-12-07).
- A `DOCTYPE` is refused, not ignored; nothing external is ever loaded; any JDK-supported encoding is accepted (2026-12-07).
- Fixed limits (depth 100, 100 attributes per element, 1,000-character names, 16 MiB per text node or attribute value), the same for every check and listed in each definition's `interpretation`; configurable limits were rejected because reports on the same data could then disagree only because of a limit (2026-12-07).
- An object is any element with a GML 3.2 `gml:id`. Duplicates in one file are reported and kept; the same id in two files is legal and only counted, because split national datasets may reuse ids (2026-12-07).
- `gml:identifier` is always indexed; INSPIRE `inspireId` comes in only through composite identifier rules the check supplies, so the generic reference definition stays free of INSPIRE (design system, principle 6). The rule's parameter shape is PROJ-7's (2026-12-07).
- Identifiers compare exactly after trimming; no URI normalization (2026-12-07).
- References and void properties are found and classified, never resolved; which forms count as internal is PROJ-7's decision (2026-12-07).
- Budget: at most 1 GiB of index and about 200 seconds per reading pass at the design target, proven in CI by a 100,000-link dataset in a 256 MiB JVM without timing assertions; the full-size run is PROJ-10's (2026-12-07).
- PROJ-5 reuses this feature's file selection, outcomes, hardening, limits and reading-problem codes, so all four checks report a broken or hostile file the same way; PROJ-5 therefore follows PROJ-4 instead of running in parallel (2026-12-07).
