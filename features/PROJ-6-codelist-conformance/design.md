# Design: PROJ-6 Codelist Conformance with Pinned Codelist Snapshots

**Spec:** [spec.md](spec.md)

## A) Components
```
CodelistConformanceCheck (…tn.codelist, the public Check)
+-- id, version, definitions, openDefinition          cheap, no side effects (AC-1, AC-4)
+-- execute: one run = one statement
    +-- check configuration    maxErrorGroups, maxOccurrencesPerGroup (shared CheckSettings);
    |                          invalid -> error CHECK_CONFIGURATION_INVALID (AC-14)
    +-- bindings               property, featureTypes, codelist, extensionValues, voidValues;
    |                          overlapping bindings -> error CHECK_PARAMETERS_INVALID (AC-2, AC-14)
    +-- codelist snapshots     context.artifact(ref), each distinct ref once, parsed with off-core
    |                          (OffJson): missing -> CODELIST_UNAVAILABLE, unreadable or members of
    |                          AC-10 missing -> CODELIST_INVALID (AC-10, AC-14)
    +-- reading                tn.gml.PropertyReader (NEW, PROJ-4's hardening through HardenedXml):
    |                          every bound property element with its href, void state, enclosing
    |                          object and gml:id-anchored path, in one pass per file (AC-5 to AC-9)
    +-- classification         valid / CODE_NOT_IN_CODELIST / CODE_RETIRED / CODE_SUPERSEDED /
    |                          CODE_EXTENSION / CODE_VOID / CODE_NOT_A_REFERENCE (AC-6 to AC-12)
    +-- findings               shared grouped evidence (tn.evidence), key = code + message;
    |                          offending code unmasked only if a plain absolute URI (AC-16 to AC-18)
    +-- value                  validValues / countedValues truncated to 12 decimals (AC-13)
    +-- evidence               one JSON file, role LOG, also for error and inconclusive (AC-15)

tn.evidence (NEW, shared by all checks; moved out of tn.schema.internal)
+-- CheckSettings, Findings, JsonOut, PathNamespaces (path rendering), CodePoints, FileProblems
tn.gml (extended)
+-- ElementPath, ElementPaths  gml:id-anchored paths with sibling indexes (moved from PROJ-5)
+-- PropertyReader, PropertyElement   bound property elements for the codelist check

artifacts/                     eleven Re3gistry exports, unchanged (AC-20 to AC-22)
+-- inspire-codelist-<Name>-2026-12-08.en.json
+-- inspire-codelists-2026-12-08.files.json        URL, retrieval date, SHA-256 per file
+-- artifacts.json                                 one entry per snapshot
scripts/fetch-codelists                            manual download and comparison (AC-23)
NOTICE                                             registry codelists, terms not yet confirmed
```

## B) Data Model
Nothing is stored beyond one `execute` call; nothing is written except the evidence file.

- **Binding:** property (namespace, local name), optional set of feature type names, codelist `ArtifactRef`, `extensionValues` (`invalid` by default), `voidValues` (`excluded` by default), and its counts: bound properties, valid, invalid, void, extension, retired or superseded, not in codelist, not a reference, counted.
- **Codelist snapshot (in memory):** `codelist.id`, extensibility (last path segment of `extensibility.id` or `.uri`: `none`, `open`, `any`, `narrower`), and a map from item `id` to its status (last path segment of `status.id` or `.uri`). The first item with an id wins if an id repeats.
- **Bound property element:** file, line, column, element name, the name of its parent if the parent is an object (has a `gml:id`), its `xlink:href` as written, whether it is void (PROJ-4's rule: `xsi:nil="true"`, or empty with `nilReason`) and its `nilReason`. Its path is built only if the occurrence is listed.
- **Group and occurrence:** as in PROJ-5 (code, masked message, exact count, number of files, listed occurrences with file, line, column, path); groups beyond the cap counted by 64-bit hash.
- **File line:** snapshot-relative path, PROJ-4 outcome (`READ`, `INCOMPLETE`, `NOT_GML_32`, `NOT_READ`), bound properties found, and the reading problem code if reading stopped.

## C) Technical Decisions
- **Shared evidence package.** PROJ-5's grouped findings, caps, JSON writer and path rendering move from `tn.schema.internal` to `tn.evidence`, so PROJ-6, PROJ-7 and PROJ-8 use one implementation. The path parts (`ElementPath` and a new tracker `ElementPaths`, which PROJ-5's `FileValidation` now uses as well) move to `tn.gml`, because they follow the reading events; `tn.evidence` depends on `tn.gml`, never the other way. The schema check's evidence bytes stay the same.
- **Reader extension instead of a second parser.** `tn.gml.PropertyReader` receives the events of `HardenedXml` (PROJ-4's hardening, limits, outcomes and positions) and hands every element with a requested name to the check when the element ends, so that PROJ-4's void rule (no child, only whitespace text) can be applied. Elements found before the file showed any GML 3.2 are held back and dropped if the file turns out `NOT_GML_32`, kept if it stops `INCOMPLETE`, as PROJ-4's object reader does. The object index of `GmlReader` is not built: the check needs no lookup, and the 256 MiB budget of AC-25 stays far away.
- **Order of decisions.** Check configuration, then bindings (overlap), then snapshots (in binding order, the first problem wins), then reading. After reading: any file `NOT_READ` or `INCOMPLETE` gives `inconclusive` (`FILE_NOT_ASSESSABLE`), else no counted value gives `inapplicable`, else `completed`. Every `error` and `inconclusive` carries its code as the single limitation and writes the evidence; the details `countedValues` and `validValues` are always given (zeros when nothing was read).
- **href wins.** An element with an `xlink:href` is a reference whatever else it carries (`nilReason`, or `xsi:nil`); only an element without `href` can be void or `CODE_NOT_A_REFERENCE` (EC-1).
- **Overlap.** A binding without `featureTypes` matches every element of its property, so it overlaps every other binding of the same property; two bindings with `featureTypes` overlap if they share a name. Either gives `CHECK_PARAMETERS_INVALID`.
- **Messages.** Fixed English templates; the codelist id and the extensibility come from the pinned snapshot and stay; the code stays only if it is a plain absolute URI (scheme `http`, `https` or `urn` in any case, at most 256 characters, only RFC 3986 characters with valid percent escapes, no whitespace, no `@`, no `?`, no `#`, an authority for `http(s)`, `urn:<nid>:<nss>` for URNs), else it is `{value}`. A `nilReason` stays if it is one of the five standard words or such a URI.
- **Snapshots through off-core.** `OffJson.parse` with its default limits (no new library); member names with spaces in the registry export are ignored.
- **Vendored files.** The eleven exports are stored as downloaded (the registry redirects `http` to `https`; the file list records the `http` URL of AC-20), byte-exact by `.gitattributes`. The fetch script is a single-file Java program like `scripts/build-schema-bundle` and needs no library.
- **Value.** `BigDecimal` division with 12 decimals, `RoundingMode.DOWN`, trailing zeros stripped, `0` for none, as off-engine's attribute completeness.

## D) Dependencies
- No new packages. `off-core` (`OffJson`, `ArtifactRef`) and `off-engine-spi` (provided), JDK `java.xml`.
- Test: the engine harness (PROJ-3), PROJ-4's dataset generator (an option adds the coded properties `surfaceCategory`, `tn:direction` and `restriction`), the PROJ-5 fixtures style.

## E) Backend Needed?
No. A library inside the plug-in JAR.

## F) Operations
- **New dependencies → health check:** none (no service)
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none
- The snapshots are downloaded once by hand (`scripts/fetch-codelists`); `verify` and CI never use the network.

## Decision Log
- **Decision:** `PropertyReader` on `HardenedXml` | **Alternative:** reading with `GmlReader` and joining references, void properties and objects afterwards | **Trade-off:** a second small event handler in `tn.gml`, but elements without `href` (AC-7), the direct-child relation (AC-5) and paths are available, and nothing is indexed (2026-12-08)
- **Decision:** a binding without `featureTypes` overlaps every binding of the same property | **Alternative:** only "both without" | **Trade-off:** stricter than the literal example, but it is the only reading under which no value is counted twice (2026-12-08)
- **Decision:** `href` wins also over `xsi:nil` | **Alternative:** `xsi:nil` makes it void | **Trade-off:** one simple rule; a reference that is also nil is rare and is judged by its code (2026-12-08)
