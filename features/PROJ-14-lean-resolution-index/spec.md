# PROJ-14: Lean Resolution Index for References and Link–Node Geometry

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-4 (GML reading), PROJ-7 (reference resolution and the shared `tn.resolution`), PROJ-8 (link–node geometry): the code this feature changes
- PROJ-10 (performance at the design target): the measuring job that proves the full-size targets; it must be on `main` before the full-size criteria can be checked

## User Stories
- As an issuer or operator, I want the reference and link–node checks to fit a 2 GiB runner at the design target, also when the four checks of a profile run two at a time, so that the PRD's promise holds and I don't need a bigger runner.
- As the maintainer, I want a memory regression to fail every build, not only the occasional full-size run, so that the index cannot quietly grow back.
- As a consumer of reports, I want the checks to give exactly the same outcomes and evidence as before, so that the change is invisible apart from memory and time.

## Out of Scope
- Any change to what the checks decide or report (outcomes, codes, counts, groups, evidence layout)
- The schema and codelist checks: they already stream (0.45 GiB and 0.10 GiB at the design target)
- A job-level shared parse across checks (an off-engine SPI matter)
- Writing index data to disk
- New definition versions: the two definitions keep version 1.0 (see AC-6)

## Acceptance Criteria

**Memory and time targets**
- [ ] AC-1: Given PROJ-10's valid design-target dataset and the statements PROJ-10 records next to its workflow, when reference resolution or link–node geometry runs alone, then its peak live heap is at most 0.4 GiB and its wall time at most 5 minutes on PROJ-10's container (2 CPUs). _(after merge, by PROJ-10's job)_
- [ ] AC-2: Given the same dataset and a worst-case reference statement (no `targetTypes`, `internalUriPrefixes` matching every identifier, and an identifier rule for `inspireId` that matches every object), when reference resolution runs alone, then its peak live heap is at most 0.6 GiB. _(after merge, by PROJ-10's job)_
- [ ] AC-3: Given PROJ-10's full run on `main` (the four checks in one assessment, parallelism 2, 2 CPUs and 2 GiB), then it passes: no `CHECK_TIMEOUT`, no memory kill, the expected outcomes and counts on both variants. _(after merge)_
- [ ] AC-4: Given the scaled dataset of 100,000 road links (PROJ-10's generator), then in every `./mvnw -B verify`: reference resolution and link–node geometry with PROJ-10's statements each complete in a separate JVM with a maximum heap of 64 MiB, and reference resolution with the worst-case statement of AC-2 in 96 MiB. These replace the 256 MiB bounds of PROJ-7 AC-22 and PROJ-8 AC-19; the test report records heap and time.

**Nothing visible changes**
- [ ] AC-5: Given every fixture and test of PROJ-4 to PROJ-10, then outcomes, values, limitations, details, counts, groups and evidence bytes are identical to before this feature, except where they contain the two definitions' digests (AC-6); the existing tests pass unchanged apart from those digests and the budget bounds of AC-4.
- [ ] AC-6: Given the definitions `xml-reference-resolution/1.0` and `inspire-tn/link-node-geometry/1.0`, then each `interpretation` gains one sentence: ids and identifier values are compared by a 128-bit hash of their exact UTF-8 bytes (after the trimming the definition already states), so a false match has a probability below 10⁻²⁰ for snapshots up to the design target. Both keep version 1.0; the pin list, the plug-in manifest and every pin of these definitions in specs, profiles and fixtures on `main` are updated to the new digests.
- [ ] AC-7: Given a reference whose target exists but has a type that is not allowed, then it still gives `WRONG_TARGET_TYPE` (not `TARGET_NOT_FOUND`); `AMBIGUOUS_TARGET`, `TARGET_NOT_ASSESSABLE`, the identifier counts (identifiers held by several objects, ids in several files, rule parts missing) and PROJ-4's reading problems and file outcomes are unchanged.
- [ ] AC-8: Given PROJ-7 AC-20, then reference resolution and link–node geometry still resolve through the same shared code with the same parameters.

**Build**
- [ ] AC-9: Given `./mvnw -B verify` on Java 21 and 25, then every check in `.factory/setup.json` is green, the coverage gates hold and forbidden-apis finds no network or process API in the main code; `docs/stack.md` describes the index as built.

## Edge Cases
- EC-1: Two different ids or identifier values with the same 128-bit hash → treated as the same key; documented in the definitions (AC-6), never tested by forging a collision.
- EC-2: A snapshot where every reference points forward into a later file (links before nodes in sorted order) → resolved exactly as before (the index is complete before any reference is judged).
- EC-3: A file not read completely → the same `TARGET_NOT_ASSESSABLE` and `FILE_NOT_ASSESSABLE` rules as before.
- EC-4: A statement with `internalUriPrefixes` but no reference that is absolute → no difference in results.
- EC-5: The deadline passes during the first or the second reading pass → reading stops and the OFE records `CHECK_TIMEOUT`, as before.

## Technical Requirements (optional)
Guidance from the analysis of the measured index (about 1.3 KB per road link, 129 MiB at 100,000 links); the factory may improve on it as long as AC-1 to AC-8 hold:
- **References are not stored.** A first reading pass builds the index; a second pass resolves each reference while it is read and feeds the grouped evidence directly. Only the evidence groups and counts grow, and they are bounded.
- **Keys are 128-bit hashes** of `(file, gml:id)` and of identifier values, each with its object type and a count for ambiguity, in compact open-addressing arrays; no id or URI strings, no line, column or enclosing object in the index (the second pass reads them from the element at hand).
- **Identifiers are indexed only when they can be used:** when the statement has `internalUriPrefixes` (absolute references can be internal), not otherwise.
- **Objects of every type stay in the index** (as hash and type only), so that `WRONG_TARGET_TYPE` remains distinguishable from `TARGET_NOT_FOUND` (AC-7).
- **Link–node geometry:** the first pass keeps, for the objects of `nodeTypes`, their position and CRS by key (about 850,000 nodes at the design target); the second pass streams the links, reads only the first and last position of each centreline and the two node references, resolves them, computes the distances and forgets the link. No link geometry, link list or reference list is kept.
- Paged arrays as today (no large contiguous arrays, no copying when they grow).

## Open Questions
- [ ] _none_

## Product Decisions
- Memory is reduced inside the checks rather than by lowering the PRD's promise: PROJ-10 measured 1.62 GiB (references) and 1.79 GiB (link–node) live at the design target, both checks fail alone at 1.5 GiB, and the analysis shows the index stores far more than lookups need (2026-12-08, issue #28, answer B).
- Targets: at most 0.4 GiB per check with PROJ-10's statements, 0.6 GiB in the worst case, so that two checks fit side by side in 2 GiB; scaled bounds in every build (64 MiB, 96 MiB at 100,000 links) catch regressions that the 256 MiB bounds of PROJ-4, PROJ-7 and PROJ-8 missed (2026-12-08).
- A second reading pass is accepted: the checks take 90–100 s at the design target, well within the 5-minute budget (2026-12-08).
- Ids and identifier values are compared by 128-bit hash; the false-match probability is documented in the two definitions. Their bytes change, but they keep version 1.0: nothing has been released or published yet, and the bytes are frozen from the first release (PROJ-12) on (2026-12-08).
- Every object stays in the index as hash and type, so that `WRONG_TARGET_TYPE` keeps its meaning; identifiers are indexed only when `internalUriPrefixes` makes them usable (2026-12-08).
