# QA Report: PROJ-14 Lean Resolution Index for References and Link–Node Geometry (#35)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-08 · **Commit:** the head of `factory/35` (see the PR)

## Result
**Production-ready:** Yes
- Acceptance criteria: 9 of 10 passed, AC-3 is checked after the merge (PROJ-10's full run on `main`)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0 (one security finding fixed during QA, see below)

## Acceptance Criteria
- ✅ AC-1: PROJ-10's valid design-target dataset (1,000,000 road links, 97 files, 5.05 GB, digest check passed), PROJ-10's statements, each check alone in a JVM with `-Xmx409m` (0.4 GiB), through `ResolutionBudgetRun` in the factory job (4 CPUs):

  | Check | Max heap | Outcome | Counts | Time |
  |---|---|---|---|---|
  | Reference resolution | 409 MiB | `earl:passed` | 6,000,000 checked, all resolved | 142.6 s |
  | Link–node geometry | 409 MiB | `earl:passed` | 1,000,000 links, 2,000,000 ends within | 97.9 s |

  Headroom probes (same dataset): reference resolution also passes with 320 MiB (149 s); link–node geometry runs out of memory at 320 MiB, so it needs between 320 and 409 MiB. Before this feature both checks failed at 1.5 GiB (PROJ-10).
- ✅ AC-2: worst-case statement (`src/test/resources/performance/worst-case-reference-statement.json`: no `targetTypes`, `internalUriPrefixes` `https://data.example.org/tn`, rule for `net:inspireId` with `{namespace}/{localId}`), reference resolution alone with `-Xmx614m` (0.6 GiB): `earl:passed`, 6,000,000 checked and resolved, 156.6 s. It runs out of memory at 480 MiB, so it needs between 480 and 614 MiB.
- ⏳ AC-3: after the merge — PROJ-10's full run on `main` (four checks, parallelism 2, 2 CPUs, 2 GiB). The capped-heap times above (98–157 s on 4 CPUs) suggest the checks stay within the 5-minute budget, but that run decides.
- ✅ AC-4: `ResolutionBudgetTest` (every `verify`) generates PROJ-10's scaled valid dataset (100,000 links, 25 files) and runs three child JVMs: reference resolution 64 MiB (`earl:passed`, 600,000 checked and resolved, about 15 s), link–node geometry 64 MiB (`earl:passed`, 100,000 links, 200,000 within, about 10 s), worst case 96 MiB (`earl:passed`, about 16 s). The figures go to `target/resolution-budget.txt`. The 256 MiB tests of PROJ-4 AC-26, PROJ-7 AC-22 and PROJ-8 AC-19 are removed.
- ✅ AC-5: every test of PROJ-5 to PROJ-10 passes unchanged apart from the pinned digests. In addition a side-by-side run of `main` (e31adb8) and this branch: both checks over every reference, topology and GML fixture snapshot and over PROJ-10's scaled defect dataset, with 8 statements (PROJ-10's, the worst case, `fragmentScope` snapshot, prefixes and identifier rules, `targetTypes` that fail): 176 runs, evidence files and check results byte for byte identical (the evidence holds no definition digest). After the hash change below the 168 fixture runs were repeated: still identical.
- ✅ AC-6: both definitions changed in exactly two places — the INPUT text now says the files are read in two passes over all files (first indexes, second checks the references / the link ends; a file's outcome is that of the first pass), and one sentence on the 128-bit hash with the 10⁻²⁰ bound was added; version stays 1.0. New digests: reference resolution `5069fefa…`, link–node geometry `49988e65…`, updated in both check classes, the plug-in manifest, `PinnedDefinitions` and `.github/workflows/performance-statements.json`; `PluginJarIT` (manifest consistency, pins) and `StatementsFileTest` pass.
- ✅ AC-7: `ReferenceResolutionTest`, `ReferenceResolverTest`, `LinkNodeGeometryTest` and the engine harness ITs (wrong type, ambiguous, not assessable, identifier counts, reading problems, file outcomes) pass unchanged; every object stays in the index with its element name.
- ✅ AC-8: both checks call the same `ReferenceResolver` with `ResolutionParameters`; link–node geometry builds its node references with `GmlSnapshot.reference` and resolves them there.
- ✅ AC-9: `GmlSnapshot` no longer keeps objects, references, void properties or identifiers; `objects()`, `object()`, `objectsById`, `objectsByIdentifier`, `references()`, `referenceAt` and `voidProperties()` are gone (`StringStore` and `KeyIndex` removed). PROJ-4's tests now read the second pass through a test helper (`Streamed`) and check the lean lookups against it on every lookup; only the "files opened" expectations changed (each file once per pass).
- ✅ AC-10: `./mvnw -B verify` green on Java 21 in the factory job (format, Error Prone + NullAway, forbidden-apis, unit tests, ITs incl. `PerformanceScaledIT`, coverage gates, javadoc). Java 25 is not installed in the job; CI runs it on the PR. `docs/stack.md` describes the index.

## Edge Cases
- ✅ EC-1: not tested by forging a collision; documented in both definitions. Keys are the first 128 bits of SHA-256.
- ✅ EC-2: the PROJ-10 datasets reference forward (links before nodes in sorted order: `road-links-*` < `road-nodes-*`); all resolved. The index is complete before pass 2.
- ✅ EC-3: pass 2 reads only READ and INCOMPLETE files and stops where the first pass stopped (`theSecondPassReadsNothingOfFilesTheFirstPassDidNotRead`, the incomplete-file tests of PROJ-4/7/8, fixtures `split-malformed`).
- ✅ EC-4: covered by the side-by-side runs with prefixes on fixtures without absolute references.
- ✅ EC-5: interruption is checked before every file in both passes and inside `HardenedXml`; the existing interruption tests of PROJ-7 and PROJ-8 pass.

## Bugs
- none open

## Security
- **Fixed during QA:** the first build hashed with MurmurHash3 x64/128, for which collisions can be constructed on purpose: a producer could make a dangling reference look resolved. The key is now the first 128 bits of SHA-256 (JDK). No measurable cost (the scaled and design-target times are unchanged).
- No network or process API in main code (forbidden-apis); no element text or attribute values in evidence, logs or exceptions (unchanged evidence bytes).

## Automated Tests
- Unit: 570+ tests incl. new `LeanIndexTest` (ids across files, duplicates in a later file, identifiers, start-tag order and void references in pass 2), `StorageTest` (paged arrays, `KeyTable`, SHA-256 vectors), `NodeTableTest` (out-of-order nodes), `ResolutionBudgetTest` (AC-4)
- Integration: all `*IT` incl. `PerformanceScaledIT` (both variants, four checks, exact counts)

## Screenshots
None (no UI).
