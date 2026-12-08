# Design: PROJ-14 Lean Resolution Index for References and Link–Node Geometry

**Spec:** [spec.md](spec.md)

## A) Components
```
tn.gml (PROJ-4's reading layer, rebuilt)
+-- GmlReader.read            PASS 1 over all listed files: file outcomes, reading problems, the lean index;
|                             an optional companion listens to the same events (the node points of PROJ-8)
+-- GmlReader.stream          PASS 2 over one file (only READ and INCOMPLETE files): hands on, in document
|                             order, the objects, identifiers, references and void properties of the element
|                             at hand; nothing is kept
+-- FileParser                one parser for both passes (same rules for objects, identifiers, references,
|                             voids, the "before the first GML" rule); it writes to a collector:
|   +-- LeanIndex             pass 1: hashes, counts, rule counts, reading problems
|   +-- Emitter               pass 2: records for the caller
+-- LeanIndex                 three hash tables of 128-bit keys (see B), plus per file: first object number,
|                             outcome, the element names of its objects
+-- Hash128                   first 128 bits of SHA-256 of the exact UTF-8 bytes (JDK)
+-- GeometryReader            unchanged rules; its per-file pass can also run as the pass-1 companion
|
tn.resolution (shared, PROJ-7 AC-20)
+-- ReferenceResolver         same rules, now looks up counts and element names in the lean index
+-- Resolution                also carries the element name of the one object found
|
tn.reference.internal.ReferenceResolution
|   pass 1 = GmlReader.read; pass 2 = GmlReader.stream file by file: every reference is selected,
|   resolved and counted while it is read; the evidence groups are fed directly
|   (the targeted path reading of listed occurrences stays as before)
|
tn.topology.internal.LinkNodeGeometry
    pass 1 = GmlReader.read with the GeometryReader as companion: the node points go into the NodeTable
    pass 2 = GeometryReader over the files that hold links: each link is judged when it ends, then forgotten
    NodeTable                 per node: object number, two coordinates, CRS, problem, position as written
```

## B) Data Model
Nothing is written to disk. Inside one check run, the index holds:

- **Ids table** — one entry per distinct `gml:id` (valid NCName) of the snapshot: 128-bit hash of the id, the number of the first object with it, its element name (a small number) and two flags: "more than one in its first file" and "also in other files". The file of the first object follows from the object number.
- **Per-file ids table** — only for ids that occur in more than one file: one entry per further (file, id), with the hash of (file, id), first object, element name, "more than one in this file".
- **Identifiers table** — one entry per distinct identifier value (`gml:identifier` and `identifierRules`): hash of the value, the first object holding it, its element name, "held by several objects". Kept whenever objects have identifiers (they give the evidence's identifier counts).
- Counters: ids in several files, identifiers held by several objects, objects with identifiers, matches and missing parts per rule; the reading problems (as before, at most 10,000 kept per code).
- For the file being read only: line and column of its objects, to report `DUPLICATE_GML_ID` with the first object's position; dropped at the end of the file.
- No id or URI strings, no line, column or enclosing object per object, no references, no void properties.

Each entry is 24 bytes in paged arrays (16 for the hash, 4 object number, 4 element name and flags), plus 4 bytes per slot of an open-addressing table that grows by 1.5× at three quarters full. About 7.7 million objects at the design target → roughly 230 MB for the ids table; the PROJ-10 statements add no identifiers table (no `identifierRules`, no `gml:identifier` in the data).

Node table (link–node only): about 50 bytes per node (850,000 at the design target → about 45 MB).

## C) Technical Decisions
- **Two reading passes instead of storing references:** a reference is judged when the second pass reads it, so only the bounded evidence grows. The index is complete before any reference is judged, so references to later files (EC-2) resolve exactly as before.
- **One parser for both passes:** the second pass uses the same `FileParser` as the first, so objects, identifiers, references, void properties and "before the first GML element" behave identically; a file's outcome is that of the first pass (only READ and INCOMPLETE files are read again; reading stops at the same point, EC-3).
- **Document order kept:** a reference on an element with `nilReason` is decided when its first child starts or it ends (void or not), and at most one such element is pending at a time, so findings come in the order of start tags as before.
- **Hash of the id, not of (file, id), as the main key:** a lookup across all files (`fragmentScope` snapshot, the fragment of an internal absolute reference) is one probe; per-file lookups use the first-file entry, and the rare ids in several files get per-file entries. Keys are compared as the first 128 bits of the SHA-256 of the exact UTF-8 bytes (collision-resistant, so that data cannot be crafted to make two ids match); a false match is below 10⁻²⁰ up to the design target (EC-1), as the definitions now say.
- **Every object stays as hash and element name,** so `WRONG_TARGET_TYPE` stays distinct from `TARGET_NOT_FOUND`, and the found element name is part of the resolution (no stored object needed for the message).
- **Link–node in two passes too:** the node points are read in the first pass from the same events as the index (the old separate node pass disappears); the second pass streams the links. Files without links are not read a second time (nothing in them can change a result).
- **Definitions:** two edits per definition (two passes; the hash sentence), version stays 1.0; the digests are updated in the check classes, the manifest, `PinnedDefinitions` and `performance-statements.json`.
- **Budgets in every build:** the three 256 MiB tests become 64 MiB runs on PROJ-10's scaled dataset (100,000 links) with PROJ-10's statements, plus a 96 MiB run of the worst-case reference statement (no `targetTypes`, `internalUriPrefixes`, `net:inspireId` rule), stored as a test resource. The design-target runs (AC-1, AC-2: 0.4 and 0.6 GiB) are made in the factory job and recorded in the QA report.

## D) Dependencies
- No new packages (the hash is a small own implementation; no library is bundled)

## E) Backend Needed?
No: a library inside the OFE's JVM.

## F) Operations
- **New dependencies → health check:** none
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none

## Decision Log
- **Decision:** open-addressing hash tables with growth | **Alternative:** append keys and sort once at the end of pass 1 (no slot table) | **Trade-off:** sorting saves about 6 bytes per object, but needs per-file duplicate tables anyway for `DUPLICATE_GML_ID` and slower lookups; the hash table meets the targets and keeps the counts incremental (2026-12-08)
- **Decision:** SHA-256 (first 128 bits) as the key hash | **Alternative:** MurmurHash3 x64/128 (first build) | **Trade-off:** MurmurHash3 is faster, but collisions can be constructed on purpose, so a producer could make a dangling reference look resolved; SHA-256 from the JDK costs a few seconds at the design target (2026-12-08)
- **Decision:** reuse `FileParser` for pass 2 through a collector | **Alternative:** a separate light reference parser | **Trade-off:** pass 2 does a little more work per element, but cannot drift from PROJ-4's rules (2026-12-08)
- **Decision:** keep the position as written in the node table | **Alternative:** re-read the positions of listed failures in a third pass | **Trade-off:** about 20 bytes per node versus a third pass and more code (2026-12-08)
- **Decision:** the targeted reading of paths for listed reference occurrences stays | **Alternative:** compute paths in pass 2 | **Trade-off:** a path's sibling indexes need the following siblings; the targeted read touches only files with listed occurrences, bounded by the caps, as before (2026-12-08)
