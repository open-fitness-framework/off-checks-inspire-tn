# PROJ-14: Lean Resolution Index for References and Link–Node Geometry

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-4 (GML reading), PROJ-7 (reference resolution and the shared `tn.resolution`), PROJ-8 (link–node geometry): the code this feature changes; the lean index replaces PROJ-4's stored object index (AC-9)
- PROJ-10 (performance at the design target): the design-target generator and statements (AC-1, AC-2, AC-4) and the full run on `main` (AC-3)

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
- Changes to PROJ-10's job (`scripts/performance`, `performance.yml`); it is used as it is (AC-3)

## Acceptance Criteria

**Memory and time targets**
- [ ] AC-1: Given PROJ-10's valid design-target dataset (1,000,000 road links) and PROJ-10's statements (`.github/workflows/performance-statements.json`), when reference resolution or link–node geometry runs alone in a JVM with a maximum heap of 0.4 GiB, then it completes with `earl:passed` and without running out of memory; the QA report records the heap used and the time. _(in the factory job, which generates the dataset as PROJ-10's run does)_
- [ ] AC-2: Given the same dataset and a worst-case reference statement, recorded in the repository with the test of AC-4: PROJ-10's three properties without `targetTypes`, `internalUriPrefixes` with the namespace of the dataset's `inspireId`s, and an identifier rule for `net:inspireId` (parts `base:namespace` and `base:localId`, template `{namespace}/{localId}`), which gives every link, node and network property an identifier; when reference resolution runs alone in a JVM with a maximum heap of 0.6 GiB, then it completes with `earl:passed` and without running out of memory; the QA report records the heap used and the time. _(in the factory job)_
- [ ] AC-3: Given PROJ-10's full run on `main` (the four checks in one assessment, parallelism 2, 2 CPUs and 2 GiB), then it passes (no `CHECK_TIMEOUT`, no memory kill, the expected outcomes and counts on both variants), and its summary marks reference resolution and link–node geometry within budget for time (at most 5 minutes each) on both variants. _(after merge)_
- [ ] AC-4: Given the scaled dataset of 100,000 road links (PROJ-10's generator), then in every `./mvnw -B verify`: reference resolution and link–node geometry with PROJ-10's statements each complete in a separate JVM with a maximum heap of 64 MiB, and reference resolution with the worst-case statement of AC-2 in 96 MiB. These replace the 256 MiB bounds of PROJ-4 AC-26, PROJ-7 AC-22 and PROJ-8 AC-19; the test report records heap and time.

**Nothing visible changes**
- [ ] AC-5: Given every fixture and test of PROJ-5 to PROJ-10, then outcomes, values, limitations, details, counts, groups and evidence bytes are identical to before this feature, except where they contain the two definitions' digests (AC-6); those tests pass unchanged apart from those digests and the budget bounds of AC-4.
- [ ] AC-6: Given the definitions `xml-reference-resolution/1.0` and `inspire-tn/link-node-geometry/1.0`, then their `interpretation` changes in two places and nowhere else: (a) where the INPUT text says that each listed file is read once ("each once", and for reference resolution "in one pass"), it says instead that the listed files are read in two passes over all files, each in the order already stated: the first indexes the objects, the second checks the references (reference resolution) or the link ends (link–node geometry); a file's outcome is that of the first pass; (b) one sentence is added: ids and identifier values are compared by a 128-bit hash of their exact UTF-8 bytes (after the trimming the definition already states), so a false match has a probability below 10⁻²⁰ for snapshots up to the design target. Both keep version 1.0; the pin list, the plug-in manifest and every other file on `main` that pins these definitions (including `.github/workflows/performance-statements.json`) are updated to the new digests.
- [ ] AC-7: Given a reference whose target exists but has a type that is not allowed, then it still gives `WRONG_TARGET_TYPE` (not `TARGET_NOT_FOUND`); `AMBIGUOUS_TARGET`, `TARGET_NOT_ASSESSABLE`, the identifier counts (identifiers held by several objects, ids in several files, rule parts missing) and PROJ-4's reading problems and file outcomes are unchanged.
- [ ] AC-8: Given PROJ-7 AC-20, then reference resolution and link–node geometry still resolve through the same shared code with the same parameters.

**PROJ-4's index**
- [ ] AC-9: Given PROJ-4's reading layer, then the lean index replaces its stored object index instead of being added beside it: no main code keeps objects with their locations and enclosing objects, the lookups that return stored objects (PROJ-4 AC-13, AC-14, AC-17) or the list of references (PROJ-4 AC-18); what an object, an identifier, a reference and its form are stays as PROJ-4 defines them. PROJ-4's tests change only where they read the stored index; what they prove about files and outcomes, reading problems, hardening, limits, encodings, identifier rules, reference forms, determinism and interruption is still proven.

**Build**
- [ ] AC-10: Given `./mvnw -B verify` on Java 21 and 25, then every check in `.factory/setup.json` is green, the coverage gates hold and forbidden-apis finds no network or process API in the main code; `docs/stack.md` describes the index as built.

## Edge Cases
- EC-1: Two different ids or identifier values with the same 128-bit hash → treated as the same key; documented in the definitions (AC-6), never tested by forging a collision.
- EC-2: A snapshot where every reference points forward into a later file (links before nodes in sorted order) → resolved exactly as before (the index is complete before any reference is judged).
- EC-3: A file not read completely → the same `TARGET_NOT_ASSESSABLE` and `FILE_NOT_ASSESSABLE` rules as before; the second pass stops at the same point as the first.
- EC-4: A statement with `internalUriPrefixes` but no reference that is absolute → no difference in results.
- EC-5: The deadline passes during the first or the second reading pass → reading stops and the OFE records `CHECK_TIMEOUT`, as before.

## Technical Requirements (optional)
Guidance from the analysis of the measured index (about 1.3 KB per road link, 129 MiB at 100,000 links); the factory may improve on it as long as the acceptance criteria hold:
- **References are not stored.** A first reading pass builds the index; a second pass resolves each reference while it is read and feeds the grouped evidence directly. Only the evidence groups and counts grow, and they are bounded.
- **Keys are 128-bit hashes** of `(file, gml:id)` and of identifier values, each with its object type and a count for ambiguity, in compact open-addressing arrays; no id or URI strings, no line, column or enclosing object in the index (the second pass reads them from the element at hand).
- **Identifiers are hashed like ids.** The evidence always reports the identifier counts (objects with identifiers, identifiers held by several objects, per rule the matches and missing parts), so their hashes are kept whenever objects have identifiers, with or without `internalUriPrefixes`; AC-2 is that worst case.
- **Objects of every type stay in the index** (as hash and type only), so that `WRONG_TARGET_TYPE` remains distinguishable from `TARGET_NOT_FOUND` (AC-7).
- **Link–node geometry:** the first pass keeps, for the objects of `nodeTypes`, their position and CRS by key (about 850,000 nodes at the design target); the second pass streams the links, reads only the first and last position of each centreline and the two node references, resolves them, computes the distances and forgets the link. No link geometry, link list or reference list is kept.
- Paged arrays as today (no large contiguous arrays, no copying when they grow).

## Open Questions
- [ ] _none_

## Product Decisions
- Memory is reduced inside the checks rather than by lowering the PRD's promise: PROJ-10 measured 1.62 GiB (references) and 1.79 GiB (link–node) live at the design target, both checks fail alone at 1.5 GiB, and the analysis shows the index stores far more than lookups need (2026-12-08, issue #28, answer B).
- Targets: at most 0.4 GiB per check with PROJ-10's statements, 0.6 GiB in the worst case, so that two checks fit side by side in 2 GiB; scaled bounds in every build (64 MiB, 96 MiB at 100,000 links) catch regressions that the 256 MiB bounds of PROJ-4, PROJ-7 and PROJ-8 missed (2026-12-08).
- A second reading pass is accepted: the checks take 90–100 s at the design target, well within the 5-minute budget; the two definitions say that the files are read in two passes (AC-6) (2026-12-08).
- Ids and identifier values are compared by 128-bit hash; the false-match probability is documented in the two definitions. Their bytes change (the hash sentence and the two reading passes), but they keep version 1.0: nothing has been released or published yet, and the bytes are frozen from the first release (PROJ-12) on (2026-12-08).
- Every object stays in the index as hash and type, so that `WRONG_TARGET_TYPE` keeps its meaning; identifier hashes are kept whenever objects have identifiers, because the evidence's identifier counts need them (2026-12-08, corrected in the pre-check before handover).
- AC-1 and AC-2 are proven in the factory job with a capped heap on the full dataset, as AC-4 does at the scaled size: PROJ-10's job runs the four checks together and measures the container, not one check's heap. A capped heap is slightly stricter than live heap. The 5-minute budget is read from PROJ-10's full run (AC-3) (2026-12-08).
- The lean index replaces PROJ-4's stored object index instead of sitting beside it, so the template carries no index that no check uses; PROJ-4's rules for objects, identifiers and references stay (2026-12-08).
