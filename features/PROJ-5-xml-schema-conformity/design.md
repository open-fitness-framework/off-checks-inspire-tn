# Design: PROJ-5 XML Schema Conformity with a Pinned Schema Bundle

**Spec:** [spec.md](spec.md)

## A) Components
```
XmlSchemaConformityCheck (…tn.schema, the public Check)
+-- id, version, definitions, openDefinition          cheap, no side effects (AC-1, AC-3)
+-- execute: one run = one statement
    +-- check configuration    maxErrorGroups, maxOccurrencesPerGroup; another member or an invalid
    |                          value -> cantTell CHECK_CONFIGURATION_INVALID (AC-19)
    +-- parameters             schema (ArtifactRef), entrySchemas (as given, AC-14, EC-6)
    +-- schema bundle          context.artifact(schema) -> missing: SCHEMA_BUNDLE_UNAVAILABLE (AC-6)
    |   +-- ZIP reading        in memory only, hardened: entry names, 10,000 entries, 256 MiB (AC-7)
    |   +-- URL keys           <host>/<path> without scheme; http and https the same entry (AC-4)
    +-- schema set             JDK XML Schema 1.0 compiler, hardened; every import and include is
    |                          answered from the bundle only; a missing schema, an undeclared
    |                          location-less import or a compile error -> SCHEMA_BUNDLE_INVALID
    +-- per file (PROJ-4 order)
    |   +-- HardenedXml        NEW public entry point of …tn.gml: PROJ-4's opening rules, encoding
    |   |                      detection, DOCTYPE refusal, limits, start-tag positions, interruption;
    |   |                      PROJ-4's own reader now uses it too (AC-8)
    |   +-- FileValidation     feeds the parser's events into the JDK validator, keeps the element
    |                          path (gml:id anchors, sibling positions), collects errors and warnings
    +-- findings               groups keyed by constraint + masked message, in order of first
    |   +-- masking            occurrence, capped; exact totals (AC-15 to AC-19)
    +-- outcome                inapplicable / failed / cantTell FILE_NOT_ASSESSABLE / passed (AC-9)
    +-- evidence               one JSON file, role LOG, also for every cantTell (AC-13, AC-14, AC-20)

artifacts/                      the TN Road schema bundle (AC-21 to AC-23)
+-- inspire-tn-ro-4.0-schemas-2026-12-07.zip          82 schema files, reproducible ZIP
+-- inspire-tn-ro-4.0-schemas-2026-12-07.files.json   URL, entry, retrieval date, SHA-256 per file
+-- artifacts.json                                    OFE index: id with retrieval date, digest, path
scripts/build-schema-bundle                           manual rebuild and comparison (AC-26)
NOTICE                                                sources, terms and retrieval date (AC-25)
```

## B) Data Model
Nothing is stored beyond one `execute` call; nothing is written except the evidence file.

- **Schema bundle (in memory):** entry key (`<host>/<path>`, host in lower case) → bytes. At most 10,000 entries and 256 MiB uncompressed in total; reading stops at the limit.
- **Bundle problem:** the code (`SCHEMA_BUNDLE_UNAVAILABLE`, `SCHEMA_BUNDLE_INVALID`) with a detail (`ARTIFACT_NOT_AVAILABLE`, `NOT_A_ZIP`, `ENTRY_NAME_NOT_ALLOWED`, `DUPLICATE_ENTRY`, `TOO_MANY_ENTRIES`, `TOO_LARGE`, `SCHEMA_MISSING`, `NAMESPACE_NOT_DECLARED`, `SCHEMA_SET_DOES_NOT_COMPILE`) and, where there is one, the ZIP entry, the URL, the namespace, or the XML Schema constraint identifier and line/column of a compile error. Never a part of a schema.
- **Group:** constraint, masked message, exact count, number of files, the listed occurrences (at most `maxOccurrencesPerGroup`). Groups beyond `maxErrorGroups` are only counted (distinct keys as 64-bit hashes in a compact set).
- **Occurrence:** file, line, column (where the validator noticed the error: the start tag for start-tag errors, the end of the event for content errors), and the path: steps of element names from the nearest element with a valid `gml:id`, each step remembering the sibling counter of its name in its parent, so that the index `[n]` is written only if the parent finally has several children of that name.
- **File line:** snapshot-relative path, outcome (`valid`, `invalid`, `notAssessable`), errors, warnings, and the PROJ-4 code if reading stopped.

## C) Technical Decisions
- **One shared reading path.** `…tn.gml` gets a public `HardenedXml` that streams one file's events through exactly the hardening PROJ-4 built (opening rules, encoding, `DOCTYPE`, limits, start-tag positions, interruption) and returns PROJ-4's file outcome and reading problem. PROJ-4's object reader is moved onto it, so a file is reported the same way by every check, and the hardening exists once.
- **Validation from the parser's events.** The validator (`javax.xml.validation.ValidatorHandler`) receives the elements, attributes, namespace declarations and text that the hardened StAX parser delivers. The data is never parsed a second time by another parser, so the limits, the `DOCTYPE` refusal and the positions are those of PROJ-4, and the check knows at every error which element is open (for the path) and what its values are (for masking).
- **Schemas only from the bundle.** The schema compiler gets an `LSResourceResolver` that resolves every location against the URL of the schema that contains it (own RFC 3986 code, `java.net` is forbidden) and answers from the bundle; every schema gets its canonical `https` URL as system id, so a schema imported once by `http` and once by `https` is loaded once. External access is switched off as a second barrier; the validator's resolver refuses everything; `xsi:schemaLocation` is never read (the compiled schema set is used as it is).
- **Missing imports are found by the resolver, not by the compiler.** The JDK compiler treats an unreadable import as a warning; the resolver records every location it cannot answer, and any such location makes the bundle invalid.
- **Masked messages from templates.** The validator's English message templates (the `cvc-*` and identity-constraint messages) are known; each argument is classified as a data value (masked as `{value}`) or a name or schema value (kept). Where a kept argument may contain quotes (patterns, enumerations, fixed values), the split is only accepted if the masked argument equals a value of the current element (its text or an attribute value, after whitespace normalisation, or one token of it); otherwise every argument is masked. An unknown message becomes `{value}`. The validator's locale is set to `Locale.ROOT` (the JDK ships no `_en` message bundle, so `Locale.ENGLISH` would fall back to the default locale's bundle), so messages are English whatever the JVM's locale.
- **Positions follow detection order.** Errors are reported at the position where the validator noticed them, which increases with the order of events; therefore the order of first occurrence (file, line, column) is the order in which groups arise, the caps keep the first groups, and no sorting is needed.
- **Outcome and reason (answer A in the issue):** `EXECUTION_ERROR` for `SCHEMA_BUNDLE_UNAVAILABLE`, `SCHEMA_BUNDLE_INVALID` and `CHECK_CONFIGURATION_INVALID`; `INCONCLUSIVE` for `FILE_NOT_ASSESSABLE`. The code is the record's only limitation line and is also in the evidence.
- **Check configuration** comes from `CheckContext.checkConfiguration()` (the OFE's check configuration file, entry by check id). The engine harness gets an option to pass one.
- **Version** of the check is a constant next to `SPEC_VERSION`; PROJ-3's consistency test already compares it with the POM and the manifest.
- **Reproducible bundle:** entries sorted by name, stored uncompressed (compression output can differ between zlib versions), fixed DOS time 1980-01-01 00:00:02 without time zone (the earliest DOS time; for 00:00:00 the JDK adds an extended timestamp in the local time zone, which would make the digest depend on the machine). The script and a test rebuild the same bytes from the entries.

## D) Dependencies
- No new packages. JDK `java.xml` (StAX, `javax.xml.validation`), `java.util.zip`; `off-engine-spi` and `off-core` (provided).
- Test: the engine harness (PROJ-3), PROJ-4's dataset generator, a local HTTP server from the JDK (`com.sun.net.httpserver`) to prove that `xsi:schemaLocation` is never accessed.

## E) Backend Needed?
No. A library inside the plug-in JAR.

## F) Operations
- **New dependencies → health check:** none (no service)
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none
- The bundle is downloaded once by hand (`scripts/build-schema-bundle`); `verify` and CI never use the network.

## Decision Log
- **Decision:** feed the validator from PROJ-4's StAX events | **Alternative:** a second SAX parse of each file by the validator | **Trade-off:** a small event bridge, but one parser, one set of limits and positions, and the open element is known for paths and masking (2026-12-07)
- **Decision:** masking by message templates with a value check | **Alternative:** masking every quoted part of a message | **Trade-off:** depends on the JDK's message texts (a test covers every template), but keeps names, patterns and enumeration values as the spec demands (2026-12-07)
- **Decision:** stored (uncompressed) ZIP for the bundle | **Alternative:** deflated ZIP | **Trade-off:** about 0.9 MB instead of about 0.2 MB in the repository, but the digest never depends on the compression library (2026-12-07)
- **Decision:** count omitted groups by 64-bit hashes | **Alternative:** keep the omitted keys | **Trade-off:** 16 bytes per distinct omitted group instead of the whole message, exact unless two keys collide (probability negligible) (2026-12-07)
- **Decision:** bundle entries at 1980-01-01 00:00:02 | **Alternative:** 00:00:00 | **Trade-off:** none in use; at 00:00:00 the JDK writes an extended timestamp in the local time zone, so the digest would depend on the machine that built it (found by the rebuild test, 2026-12-07)

## Implementation notes (build)
- `tn.gml.HardenedXml` is the shared reading entry point: PROJ-4's `FileParser` and the schema check's `FileValidation` both receive its StAX events, so both checks read with the same hardening, limits and positions.
- `tn.schema.XmlSchemaConformityCheck` is the public check. Everything else is in `tn.schema.internal`: `SchemaBundle` (ZIP in memory, limits), `BundleUrls` (entry keys, RFC 3986 resolution), `SchemaSet` (compiles from the bundle only and records missing imports), `FileValidation` (event bridge, paths, sibling indexes), `Masking`, `Findings` (groups and caps), `CheckSettings`, `SchemaConformity` (order of checks, outcome, evidence) and `JsonOut`.
- Measured (AC-28): 100,000 generated links (12 files, 203 MiB) in a 512 MiB JVM, with a heap pool peak of about 174 MiB and about 12 s (`target/schema-validation-budget.txt`).
- The engine (off-engine 0.1.0) refuses an order whose snapshot has no file (`EMPTY_SNAPSHOT`) before any check runs. The check's own rule (no files: inapplicable) is tested directly. This is intended: an empty directory cannot be bound (off-engine PROJ-4 AC-11); decided by the human on 2026-12-08.
