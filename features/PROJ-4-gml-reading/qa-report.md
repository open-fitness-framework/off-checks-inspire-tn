# QA Report: PROJ-4 GML Reading: Snapshot Files, Hardened Parsing, Object Index and References (#11)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-07 · **Commit:** branch `factory/11` (`3b01009` plus this report)

## Result
**Production-ready:** Yes
- Acceptance criteria: 28 of 28 passed locally (AC-27 on Java 21 here; Java 25 is covered by the CI matrix of the pull request)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0 open (three found and fixed during the build, see "Bugs")

## Acceptance Criteria
- ✅ AC-1: A directory snapshot reads exactly `files()`, deduplicated, in code-point order (a supplementary-plane name sorts after U+FF21, unlike UTF-16 order); a test opener records that `unlisted.gml` in the fixture directory is never opened. A single-file snapshot reads only that file (`GmlReaderFilesTest`).
- ✅ AC-2: `.txt`, `.zip` and `.gml` are all read as XML; each file gets exactly one of `READ`, `INCOMPLETE`, `NOT_GML_32`, `NOT_READ`. `INCOMPLETE` keeps and marks (`fromIncompleteFile`) objects, references and void properties; `NOT_GML_32` and `NOT_READ` deliver nothing.
- ✅ AC-3: All eight codes are produced by tests (`DeterminismTest.messagesContainNoElementTextAndNoAttributeValues` hits all eight in one snapshot). A ZIP archive and a text file give `XML_NOT_WELL_FORMED`. `LIMIT_EXCEEDED` names the limit (`ReadingProblem.limit()` and the message).
- ✅ AC-4: Problems are sorted by path (code points), line, column, code; problems without location come first within their file. Missing, unlistable and broken files each get an outcome.
- ✅ AC-5: Internal subset, `SYSTEM`, `PUBLIC` and bare `<!DOCTYPE a>` → `NOT_READ` with `DTD_NOT_ALLOWED` at the `<` of the declaration; the entity is not expanded, the local HTTP server receives no request and only the listed file is opened (`HardeningTest`).
- ✅ AC-6: `xsi:schemaLocation`, `xsi:noNamespaceSchemaLocation` and `xi:include href` pointing to a local HTTP endpoint and to a file outside the snapshot: zero requests, only the listed file opened, `xi:include` is an ordinary element (it even becomes an object when it carries a `gml:id`), outcome `READ`.
- ✅ AC-7: UTF-8 with and without BOM, without declaration, UTF-16 LE/BE with BOM, ISO-8859-1 declared: all `READ` with the same objects, lines and columns as the UTF-8 file (`EncodingTest`). Undecodable byte → `ENCODING_ERROR` at its line and column; unknown encoding → `ENCODING_ERROR` at 1:1. UTF-32 is also supported.
- ✅ AC-8: For each limit a file exactly at it reads normally and one more stops with `LIMIT_EXCEEDED`: depth 100/101, 100/101 attributes, 1,000/1,001 characters for element name, attribute name and prefix, 16,777,216/16,777,217 characters for a text node and an attribute value (`LimitsTest`). References count as one character, CR LF as one.
- ✅ AC-9: Reading streams; no limit beyond AC-8 (the 100,000-link dataset of AC-26 is 203 MiB in 12 files).
- ✅ AC-10: Every element with a GML 3.2 `gml:id` in any namespace is an object with file, start-tag line and column, name, id, member/nested and enclosing object (`ObjectsTest`): members under `wfs:member`, `gml:featureMembers`, `base:member` and the root itself; features by value and geometries are nested with their feature's id.
- ✅ AC-11: Empty, digit-first, space and colon ids → `INVALID_GML_ID` at their location, not in the id index, outcome unchanged.
- ✅ AC-12: Each repetition in one file → `DUPLICATE_GML_ID` with its own and the first location; all occurrences stay in the index.
- ✅ AC-13: Lookup by file and id and by id alone in file and document order; `idsInSeveralFiles()` counts ids used in more than one file, without a reading problem.
- ✅ AC-14: `gml:identifier` (direct child of an object) is indexed by code space and value and by value alone.
- ✅ AC-15: Composite rules (`IdentifierRule`): `{namespace}/{localId}` over `net:inspireId/base:Identifier/…` across files; several rules at once; objects whose property lacks a needed child are counted per rule (`ruleIncomplete`), no problem.
- ✅ AC-16: Values are trimmed of XML whitespace only; `http://a/b` ≠ `https://a/b` ≠ `http://a/b/` ≠ `HTTP://a/b`.
- ✅ AC-17: Lookups return every holder; `identifiersHeldBySeveralObjects()` counts shared values.
- ✅ AC-18: Every `xlink:href` on any element is delivered with location, element, nearest enclosing object and value as written; `href` without namespace and `gml:href` are not references (`ReferencesTest`).
- ✅ AC-19: All seven forms, with resolution against the referencing file's directory, the resolved path and its listed flag, fragments as written (`UriReferencesTest`, 82 cases including IPv6 literals, percent-encoding, `..` above the root).
- ✅ AC-20: The reader opened only the listed files while delivering file and absolute references; no network API exists in the main classes (forbidden-apis).
- ✅ AC-21: `xsi:nil="true"` (also `1`, with whitespace) and empty elements with `nilReason` are void properties with `nilReason`; content or a child element makes it not void.
- ✅ AC-22: `xlink:title`, `role`, `type`, `arcrole`, `show`, `actuate` change nothing (compared with the same file without them).
- ✅ AC-23: The same snapshot read twice, in another thread and under locale `tr-TR`, gives identical files, problems, objects, identifiers, references, void properties and counts.
- ✅ AC-24: Messages are built from code, path, numbers, limit and (for duplicates only) the `gml:id`; JDK parser messages are never used. Markers in element text and attribute values never appear in any message.
- ✅ AC-25: Interrupting a thread that reads an endless file stops it well within five seconds with `InterruptedException` (not a reading problem); interruption while opening or in the first bytes is also an `InterruptedException`.
- ✅ AC-26: Generated dataset (100,000 links, 12 files, 203.2 MiB) indexed in a separate JVM with `-Xmx256m`: **500,001 objects, 300,001 identifiers, 800,000 references, 100,001 void properties, 129.2 MiB heap retained after a full GC, 4.1 s** (figures from `target/gml-reading-budget.txt`; no timing assertion). Sum of the heap pools' peaks: 243.0 MiB.
- ✅ AC-27: `./mvnw -B verify` runs 232 unit and 19 integration tests; `format`, `build`, `workflows`, `reproducible` green on Java 21; coverage 97.8 % lines and 94.1 % branches; forbidden-apis scanned 39 classes with 0 errors. Java 25: CI matrix.
- ✅ AC-28: The main JAR contains only own classes, `META-INF/LICENSE`, `MANIFEST.MF` and Maven metadata: no `Check` service file, no plug-in manifest, no definition; `PluginJarIT`, `JarContentRulesTest`, `ManifestConsistencyTest`, `DefinitionPinsTest` pass.

## Edge Cases
- ✅ EC-1: Empty file → `NOT_READ`, `XML_NOT_WELL_FORMED` at 1:1.
- ✅ EC-2: UTF-8 BOM with `encoding='ISO-8859-1'`, UTF-16 BOM with `UTF-8` or the other byte order → `NOT_READ`, `ENCODING_ERROR`.
- ✅ EC-3: Missing file, a directory, an open failure → `NOT_READ` with `FILE_UNREADABLE`; an I/O error after the first object → `INCOMPLETE` with `FILE_UNREADABLE` and a position.
- ✅ EC-4: A symbolic link to a file, a path through a linked directory, `../` and `sub/../../` → `NOT_READ`, `FILE_UNREADABLE`, never opened.
- ✅ EC-5: GML 3.1.1 file → `NOT_GML_32`; mixed file → `READ`, the 3.1.1 `gml:id` is no object.
- ✅ EC-6: Malformed end after the last object → `INCOMPLETE`, both objects kept and marked.
- ✅ EC-7: Feature by value and geometries are nested objects of the enclosing feature.
- ✅ EC-8: `xlink:href` on the root collection without id → no enclosing object.
- ✅ EC-9: `" #top "` → `LOCAL_FRAGMENT`, value delivered as written.
- ✅ EC-10: `data.gml#self` in the single-file snapshot `data.gml` → `FILE_FRAGMENT`, resolved to `data.gml`, listed.
- ✅ EC-11: 10,005 invalid ids and 10,004 duplicates: counts exact, the first 10,000 per code kept in order.
- ✅ EC-12: `gml:identifier` without `codeSpace` → indexed with none and by value.
- ✅ EC-13: Two rules giving the same identifier for one object → indexed once.
- ✅ EC-14: `nilReason` on an element with content or with a child → not a void property.

## Bugs
None open. Found and fixed during the build:
- An empty `gml:id` as the very first stored string failed in the string store; a broad catch had turned this into `XML_NOT_WELL_FORMED`. Fixed, and the catch now covers only the parser's own calls.
- A string longer than one storage chunk made the following strings land in the wrong chunk. Fixed, covered by `StorageTest`.
- A failure to close a file after it was read changed its outcome (the JDK parser closes the stream itself at the end). Fixed, covered by `GmlReaderFilesTest`.

## Security
- DOCTYPE refused before the parser sees it; the JDK default StAX factory (never a service-loaded one) runs additionally without DTD support, external entities or external access, with a resolver that refuses everything.
- No network or process API in the main classes (forbidden-apis); references are classified by own RFC 3986 code, never resolved.
- Listed paths are checked lexically and on disk (no symbolic link on the way, regular file) and opened with `NOFOLLOW_LINKS`.
- Residual risk, by the spec's limits: one start tag may hold up to 100 attributes of 16 MiB each, and namespace declarations do not count towards the 100; the JDK parser buffers a start tag in memory. Real data is far below this.

## Automated Tests
- Unit (surefire): `GmlReaderFilesTest` (19), `EncodingTest` (14), `LimitsTest` (9), `HardeningTest` (4), `ObjectsTest` (7), `IdentifiersTest` (7), `ReferencesTest` (5), `UriReferencesTest` (82), `DeterminismTest` (5), `StorageTest` (6), `BudgetTest` (1, separate JVM), plus the existing 73.
- Integration (failsafe): `PluginJarIT` (6), `EngineHarnessIT` (13).
- Fixtures: `src/test/resources/fixtures/gml/` (road network, encodings, hostile, broken); large inputs are generated at test time.
