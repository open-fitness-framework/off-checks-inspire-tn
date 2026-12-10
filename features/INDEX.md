# Features

> Central overview. `/init` created the feature map, `/write-spec` writes the specs, the factory maintains the status.

Next free ID: PROJ-17

| ID | Feature | Type | Status | Folder |
|----|---------|------|--------|--------|
| PROJ-1 | Conventions check | Platform | Done | [PROJ-1-conventions-check](PROJ-1-conventions-check/) |
| PROJ-2 | CI (Maven, Java 21 and 25, Dependabot) | Platform | Done | [PROJ-2-ci-test](PROJ-2-ci-test/) |
| PROJ-3 | Plug-in wiring: shaded plug-in JAR with content rules, manifest consistency test (PROJ-19 format v1), definition pins, engine harness (`off-engine-core`), proven with a test-only sample plug-in | Product | Done | [PROJ-3-plugin-wiring](PROJ-3-plugin-wiring/) |
| PROJ-4 | GML reading: snapshot files with one outcome each, hardened parsing with fixed limits, object index by `gml:id` and identifiers, references and void properties classified (never resolved), reading problems; shared by all four checks | Product | Done | [PROJ-4-gml-reading](PROJ-4-gml-reading/) |
| PROJ-5 | XML schema conformity with a pinned schema bundle (URL-mirrored ZIP, `entrySchemas`), grouped evidence with masked messages and `gml:id`-anchored paths, the TN Road schema bundle and `NOTICE`; reuses PROJ-4's file rules | Product | Done | [PROJ-5-xml-schema-conformity](PROJ-5-xml-schema-conformity/) |
| PROJ-6 | Codelist conformance: measurement of the valid share of coded values (`xlink:href`) per binding to pinned Re3gistry snapshots, with `extensionValues` and `voidValues`; the eleven TN codelist snapshots | Product | Done | [PROJ-6-codelist-conformance](PROJ-6-codelist-conformance/) |
| PROJ-7 | Reference resolution across files: listed properties, target types, `fragmentScope`, `internalUriPrefixes` and identifier rules; external references counted, unread files never false failures; resolution shared with PROJ-8 | Product | Done | [PROJ-7-reference-resolution](PROJ-7-reference-resolution/) |
| PROJ-8 | Link–node geometry topology: link ends within a tolerance in metres of their nodes (geodesic for ETRS89/WGS 84, planar for projected CRSs), `ENDS_SWAPPED`, not-assessable ends, distance histogram; node references resolved as in PROJ-7; no geometry library | Product | Done | [PROJ-8-link-node-geometry](PROJ-8-link-node-geometry/) |
| PROJ-9 | Example profile (routing, five requirements), seven fixtures each breaking one requirement, end-to-end with the released OFE: CLI (`checks list`, `--verify`, `assess`) in every build, `serve` with the runner from a derived image in CI; reports verified and evaluated with off-core (FIT / NOT_FIT) | Product | Done | [PROJ-9-example-profile-e2e](PROJ-9-example-profile-e2e/) |
| PROJ-10 | Performance at the design target: the four checks in one assessment (1 million links, about 5 GB) in a 2-CPU, 2 GiB container, valid and defect variants with recorded digests, tiered budgets, manual workflow, local Docker run and release gate | Product | Done | [PROJ-10-performance](PROJ-10-performance/) |
| PROJ-11 | Template guide: README in eleven sections for plug-in authors, operators and profile authors, walk-through from the sample plug-in, operator Compose example (`serve` with the runner, read-only mounts, plug-in allowlist, runner sizing) beside the derived image; README commands, Compose example and links tested | Product | Done | [PROJ-11-template-documentation](PROJ-11-template-documentation/) |
| PROJ-12 | Release on factory-pipelines' shared release component (`java-release` v0.4.0): one tag and one approval; gates incl. Docker service path and the full performance run; Maven Central (JAR, sources, javadoc, SBOM, signatures) and GitHub Release (JAR, artifacts archive, definitions, `SHA256SUMS`, attestations, notes with digests and figures); released definitions frozen in the version PR; dry run and rehearsal; README downloads | Product | Done | [PROJ-12-release](PROJ-12-release/) |
| PROJ-13 | Publishing the definitions to the OFC: each release's four definitions from its GitHub Release (checked against `SHA256SUMS` and attestations), automatically after a release once an OFC is configured and by hand for any released version; look-up first, nothing sent on a collision; environment `ofc` with `OFC_PUBLISHER_TOKEN`; tested against the real OFC 0.1.1 image in CI | Product | Done | [PROJ-13-ofc-definition-publishing](PROJ-13-ofc-definition-publishing/) |
| PROJ-14 | Lean resolution index: references resolved in a second reading pass, ids and identifiers as 128-bit hashes, link–node geometry streamed; reference and link–node checks at most 0.4 GiB at the design target, scaled bounds tightened, results unchanged | Product | Done | [PROJ-14-lean-resolution-index](PROJ-14-lean-resolution-index/) |
| PROJ-15 | Performance in the check runner's worker layout: every performance run also assesses each variant through `ofe serve` and the runner of `deploy/compose.yml` (2 CPUs, two statements at once, 1 GiB worker, 2 GiB container), data downloaded over HTTPS; both layouts side by side; small size in CI; README sizing measured | Product | Done | [PROJ-15-runner-layout-performance](PROJ-15-runner-layout-performance/) |
| PROJ-16 | Live heap budget in the performance job: in-process, the peak live heap (what the checks keep alive) is judged at 80 % of the worker heap of `deploy/compose.yml`, the container peak is shown without a mark; shown in summary, results and release notes | Product | Planned | [PROJ-16-live-heap-budget](PROJ-16-live-heap-budget/) |

**Build order:**
```
P0: PROJ-1 → PROJ-2 → PROJ-3 → PROJ-4 → PROJ-5 → PROJ-6 ∥ PROJ-7 → PROJ-8
P1: PROJ-10 (after PROJ-5 to PROJ-8) → PROJ-14 (after PROJ-10: the full run showed the reference and link–node checks need too much memory) · PROJ-9 (after PROJ-5 to PROJ-8 and OFE 0.2.0, the first release with off-engine PROJ-19) → PROJ-11 (after PROJ-9 and the first full run after PROJ-14) → PROJ-15 (after PROJ-11: measures the runner of its Compose example) → PROJ-12 → PROJ-13
P2: PROJ-16 (after PROJ-10, PROJ-12, PROJ-15 and #65, the figures with OFE 0.3.0)
Product features start as soon as PROJ-2 is done. "∥" means independent; features still go to the factory one at a time.
```

Dependencies in detail (provisional until each spec is written; the spec's own Dependencies section decides): PROJ-2 ← 1 · PROJ-3 ← 2 · PROJ-4 ← 3 · PROJ-5 ← 3, 4 · PROJ-6 ← 4, 5 · PROJ-7 ← 4, 5 · PROJ-8 ← 4, 5, 7 · PROJ-9 ← 3, 5, 6, 7, 8 and OFE 0.2.0 (the first release with off-engine PROJ-19) · PROJ-10 ← 3, 5, 6, 7, 8 · PROJ-11 ← 3, 9, 10, 14 and OFE 0.2.0 (off-engine PROJ-19, PROJ-20 and PROJ-21) · PROJ-12 ← 9, 10, 11, 14, 15 and factory-pipelines v0.4.0 (`java-release`) (unconfirmed terms of the ISO 19139 schemas and the INSPIRE codelists do not block it; the release notes name them) · PROJ-13 ← 9, 12 and off-catalogue 0.1.1 (its PROJ-4, PROJ-5, PROJ-6) · PROJ-14 ← 4, 7, 8, 10 · PROJ-15 ← 9, 10, 11, 14 and OFE 0.2.0 (off-engine PROJ-20, check workers) · PROJ-16 ← 10, 12, 15

Questions left to each feature's `/write-spec` (briefing §8):
- PROJ-5: how warnings, validator limits and very many errors are handled; which INSPIRE ATS tests the definition corresponds to.
- PROJ-6: test or measurement; how extensible codelists and void values (`nilReason`) count; the codelist snapshot format (the registry's own JSON export).
- PROJ-7: which reference forms count as internal (local `#id`, the dataset's identifier URIs); how references outside the snapshot count (proposal: counted and reported, never a failure).
- PROJ-8: CRS handling and the unit of the tolerance (metres on geographic coordinates such as ETRS89); multi-part and 3D geometries.
- PROJ-9 and PROJ-12: the OFE version to pin (settled: OFE 0.2.0, released 2026-12-08, is the first release with off-engine PROJ-19).

**Status:** Roadmap (no spec yet) → Planned (spec written) → Done (merged; the factory sets it on the default branch). The progress in between is shown on the board.
