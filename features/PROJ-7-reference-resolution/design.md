# Design: PROJ-7 Reference Resolution Across the Files of a Snapshot

**Spec:** [spec.md](spec.md)

## A) Components
```
XmlReferenceResolutionCheck (…tn.reference, the public Check)
+-- id, version, definitions, openDefinition          cheap, no side effects (AC-1, AC-4)
+-- execute: one run = one statement
    +-- check configuration    maxErrorGroups, maxOccurrencesPerGroup (shared CheckSettings);
    |                          invalid -> cantTell EXECUTION_ERROR CHECK_CONFIGURATION_INVALID
    +-- entries of properties  property, featureTypes, targetTypes; overlapping entries ->
    |                          cantTell EXECUTION_ERROR CHECK_PARAMETERS_INVALID (AC-2, AC-14)
    +-- resolution parameters  shared ResolutionParameters: fragmentScope, internalUriPrefixes,
    |                          identifierRules; a rule IdentifierRule rejects ->
    |                          CHECK_PARAMETERS_INVALID (AC-11, AC-14)
    +-- reading                PROJ-4's GmlReader with the identifier rules: file outcomes,
    |                          objects by gml:id and identifier, references, void properties
    +-- selection              references and void properties of the listed properties, by the
    |                          nearest enclosing object's type (AC-5)
    +-- resolution             shared ReferenceResolver: resolved / unresolved (code) /
    |                          not assessable / external / invalid (AC-6 to AC-13)
    +-- findings               shared grouped evidence (tn.evidence), key = code + message naming
    |                          the property and types; occurrences with target (AC-16, AC-17)
    +-- paths                  second, targeted pass (PropertyReader) only over files with listed
    |                          occurrences, to build their gml:id-anchored paths
    +-- outcome                precedence of AC-14; details with the totals
    +-- evidence               one JSON file, role LOG, also for cantTell (AC-15)

tn.resolution (NEW, shared by PROJ-7 and PROJ-8; AC-20)
+-- FragmentScope              file (default) or snapshot
+-- ResolutionParameters       reads and writes fragmentScope, internalUriPrefixes, identifierRules
+-- ReferenceResolver          resolves one PROJ-4 Reference against a GmlSnapshot
+-- Resolution, ResolutionClass, ResolutionCode   the result of one reference
+-- ReferenceTargets           the unmasked-target rule of AC-17 (also PROJ-8's "node")

tn.evidence (extended)
+-- Findings                   occurrences get an optional "target"; add() tells whether listed
+-- PlainUris                  the plain absolute URI rule, moved out of PROJ-6's Messages

src/main/resources/definitions/xml-reference-resolution-1.0.json   the definition (AC-1 to AC-3)
plug-in manifest, service file, PinnedDefinitions                  registration (AC-4)
```

## B) Data Model
Nothing is stored beyond one `execute` call; nothing is written except the evidence file.

- **Entry** (one element of `properties`): property name, optional feature type names, optional target type names, and its counts: checked, resolved, unresolved per code (`TARGET_NOT_FOUND`, `AMBIGUOUS_TARGET`, `WRONG_TARGET_TYPE`, `TARGET_FILE_NOT_IN_SNAPSHOT`, `NO_FRAGMENT`), not assessable, external per PROJ-4 form (`OUTSIDE_SNAPSHOT`, `ABSOLUTE`, `ABSOLUTE_FRAGMENT`), invalid, void.
- **Resolution parameters:** fragment scope, URI prefixes (order kept, as given), identifier rules (PROJ-4's `IdentifierRule`, in the order given).
- **Resolution of one reference:** its class, its code (for unresolved, invalid and not assessable) and the index of the target object if resolved.
- **Identifier counts:** objects with at least one identifier, identifier values held by several objects, and per rule the objects matched and those with a part missing (PROJ-4's counts).
- **Group and occurrence:** as in PROJ-5/PROJ-6, plus `target` per occurrence (the reference as written, or `{value}`).
- **File line:** snapshot-relative path, PROJ-4 outcome, checked references found in it, and the reading-problem code if reading stopped.

## C) Technical Decisions
- **One reading pass with PROJ-4's index.** `GmlReader` already gives everything the resolution needs: references with their form, resolved path and fragment, objects by `gml:id` per file and across files, identifiers (`gml:identifier` and rules), file outcomes. The check walks the references in file and document order, so groups come out in order of first occurrence.
- **Paths only where listed.** PROJ-4's references carry file, line and column but no path. A second pass with PROJ-6's `PropertyReader` runs only over files that have a listed occurrence and only for the listed property names; it matches elements by line and column and keeps the paths of the listed occurrences only. The cost is bounded by the caps; files without findings are never read twice.
- **Shared resolution in its own package.** `tn.resolution` holds the parameters (read from the same three members of a statement's parameters), the resolver and the target rule, all public so PROJ-8's check calls exactly the same code with the same parameter objects. Target types are passed per call, so PROJ-8 can use its `nodeTypes` or none.
- **Resolution rules** (AC-7 to AC-13, compared exactly, values trimmed by PROJ-4):
  - `LOCAL_FRAGMENT`: objects with that `gml:id` in the same file; with `snapshot` and none there, in every file.
  - `FILE_FRAGMENT`: file not listed → `TARGET_FILE_NOT_IN_SNAPSHOT`; else objects with that `gml:id` in that file. `FILE` → `NO_FRAGMENT`. `OUTSIDE_SNAPSHOT` → external. `INVALID` → `INVALID_REFERENCE`.
  - `ABSOLUTE`/`ABSOLUTE_FRAGMENT`: internal only if the trimmed value starts with a prefix; then objects holding that identifier value; with a fragment and no identifier match, objects with that `gml:id` in every file.
  - Lookup: none → `TARGET_NOT_FOUND`, several → `AMBIGUOUS_TARGET`, one of another type → `WRONG_TARGET_TYPE`, else resolved.
  - A `TARGET_NOT_FOUND` stays definite only for a `FILE_FRAGMENT` to a completely read file, or a `LOCAL_FRAGMENT` with scope `file` in a completely read file, or when every file was read completely; otherwise it becomes `TARGET_NOT_ASSESSABLE` (not a failure, counted only).
  - The fragment is compared as written (not percent-decoded), as PROJ-4 keeps it; a `gml:id` is an NCName, so an escaped fragment cannot match.
- **Selection.** A reference belongs to an entry if its element has the entry's property name and, with `featureTypes`, the nearest enclosing object (the referencing element itself excluded) has one of those names. An entry without `featureTypes` overlaps every other entry of the same property (as PROJ-6). An element that is void (PROJ-4) counts only as void, even if it also has an `xlink:href` (spec AC-5: a void property is not a reference).
- **Messages name elements with prefixes of the evidence's `namespaces` map.** Groups are keyed internally by code and the names in `{namespace}localName` form; when the evidence is written, the paths are rendered first (document prefixes), then the messages use the same prefixes, and a namespace with no prefix yet gets a numbered `ns<n>` entry in the map. Every group has at least one listed occurrence whose path ends at the property, so the property is always written with its document prefix (e.g. `net:startNode: target not found`).
- **Reading problems** that stopped a file (`FILE_UNREADABLE`, `XML_NOT_WELL_FORMED`, `ENCODING_ERROR`, `DTD_NOT_ALLOWED`, `LIMIT_EXCEEDED`) are listed as groups, as in PROJ-5 and PROJ-6, after the file's references; they never change the outcome beyond `FILE_NOT_ASSESSABLE`.
- **Target rule** (AC-17): unmasked if it is a fragment reference (`#` + NCName, optionally after a relative path of letters, digits, `.`, `-`, `_`, `/`), or a plain absolute `http`/`https`/`urn` URI (PROJ-6's rule) optionally followed by `#` + NCName, at most 256 characters in total; otherwise `{value}`. The rule is checked on the value without its surrounding XML whitespace (PROJ-4's trimming); an unmasked target is written exactly as in the data, surrounding whitespace included (EC-7). Whitespace inside the value always masks it.
- **Outcome order:** check configuration, then entries (overlap), then identifier rules, before reading; after reading: failed, then `FILE_NOT_ASSESSABLE`, then inapplicable, then passed. Every `cantTell` carries its code as the single limitation and writes the evidence.
- **Performance (AC-22).** PROJ-4's compact index is the only large structure; the resolver builds no further index. The generator gets an option to write node references as `#id` so that the 100,000-link run exercises `fragmentScope` `snapshot` across files.

## D) Dependencies
- No new packages. `off-core` (JSON model) and `off-engine-spi` (provided), JDK `java.xml`.
- Test: the engine harness (PROJ-3), PROJ-4's dataset generator, new small TN Road fixtures under `src/test/resources/fixtures/reference/` (with road links, nodes and a property feature with `net:networkRef`).

## E) Backend Needed?
No. A library inside the plug-in JAR.

## F) Operations
- **New dependencies → health check:** none (no service)
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none

## Decision Log
- **Decision:** paths through a targeted second pass | **Alternative:** extend PROJ-4's index with a path per reference | **Trade-off:** files with findings are read twice, but the index stays compact for 2 GiB design targets (2026-12-08)
- **Decision:** shared package `tn.resolution` | **Alternative:** resolution inside `tn.reference.internal` | **Trade-off:** one more public package, but PROJ-8 can call it without depending on another check's internals (2026-12-08)
- **Decision:** a void property with an `xlink:href` counts only as void | **Alternative:** PROJ-6's "href wins" | **Trade-off:** differs from PROJ-6, but follows AC-5 literally (announced in the check, 2026-12-08)
- **Decision:** an entry without `featureTypes` overlaps every entry of the same property | **Alternative:** only "both without" | **Trade-off:** stricter, but no reference is ever checked twice (announced in the check, 2026-12-08)
- **Decision:** messages use the evidence's prefixes with `ns<n>` fallback | **Alternative:** `{namespace}localName` in messages | **Trade-off:** slightly more code at write time, readable messages as in the spec's examples (2026-12-08)
