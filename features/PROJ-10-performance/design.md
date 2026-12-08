# Design: PROJ-10 Performance at the Design Target

**Spec:** [spec.md](spec.md)

## A) Components
```
.github/workflows/performance.yml              the job: workflow_dispatch (any branch) and workflow_call
|                                              (PROJ-12's release); contents: read; 90-minute timeout;
|                                              runs scripts/performance and uploads the results (30 days)
+-- .github/workflows/performance-statements.json   the four statements of AC-5, next to the workflow
|
scripts/performance                            THE one implementation of a run (GitHub and local):
|                                              checks Docker, CPUs, memory and disk; builds the JAR;
|                                              builds the measuring image; per variant:
|                                              generate -> digest check -> assess (2 CPUs, 2 GiB) -> delete;
|                                              then the report (summary + JSON); exit code = verdict
+-- scripts/performance.Dockerfile             the image: the OFE's JRE base image (same digest as
|                                              off-engine's Dockerfile), the plug-in JAR, the test harness
|                                              classes with their test-scope libraries, the vendored
|                                              artifacts and the recorded files; nothing is downloaded at run time
|
src/test/java/.../tn/gml/RoadDatasetGenerator  extended: the "design target" layout
|   +-- sizes            full (1,000,000 links, 16 regions), scaled (100,000, 4), small (1,000, 2)
|   +-- seed             fixed (recorded); a SplitMix64 hash of (seed, region, object), so the bytes
|   |                    are identical on every machine and JVM, and files can be written in parallel
|   +-- network          per region a grid of nodes (about 0.85 nodes per link), links between neighbours,
|   |                    12 positions per link on average (2 to 22), EPSG 4258, 6 decimals
|   +-- objects          RoadLink, RoadNode, FormOfWay, RoadSurfaceCategory, TrafficFlowDirection,
|   |                    AccessRestriction (one of each property per link), one TransportNetwork;
|   |                    every object with gml:id and inspireId; schema-valid against the TN Road bundle
|   +-- files            6 per region (one per feature type) + road-network.gml = 97 files at full size;
|   |                    references written as file#id
|   +-- defect variant   the same data with planted defects (exact counts, see B)
|   +-- the old generate(...) overloads stay unchanged for the per-check budget tests
|
src/test/java/.../tn/performance/              the run, used by the image and by verify
|   +-- PerformanceMain       entry point of the image: generate | assess | report
|   +-- Datasets              reads src/test/resources/performance/datasets.json (sizes, seed, per-file
|   |                         SHA-256, objects, bytes and expected counts per size and variant)
|   +-- Statements            reads the statements file and checks its artifact refs against artifacts/
|   +-- Assessment run        one assessment through EngineHarness: 4 statements, ExecutionSettings.defaults()
|   |                         (10 minutes, parallelism = CPUs), snapshot used in place (no copy)
|   +-- CheckTimes            listens to the engine's own CHECK_FINISHED event (durationMs per statement)
|   +-- MemorySampler         samples the container's cgroup memory every 200 ms
|   +-- Expectations          the result rules of AC-11 to AC-14, compares evidence counts with datasets.json
|   +-- Report                summary.md (job summary) and results.json from the per-variant step files
|
src/test/java/.../tn/plugin/EngineHarness      two additions: a no-copy directory snapshot, and the
|                                              execution settings per assessment (the defaults stay 1 / 1 min)
src/test/java/.../tn/performance/DatasetDigestsTest     AC-8: regenerates "small", both variants, compares digests
src/test/java/.../tn/plugin/PerformanceScaledIT          AC-9: "scaled", both variants, four checks, exact counts
docs/operations.md                                       AC-18: section 1 row, the job, its runbook
```

## B) Data Model
Nothing is stored at runtime. Files written by a run:

- **Recorded in the repository** (`src/test/resources/performance/datasets.json`): the seed; per size the number of links and regions; per size and variant every file name with its SHA-256 and byte size, the object counts per feature type and the expected counts of every check. They change only together with the generator (EC-4).
- **Planted defects** (defect variant, chosen by the seeded hash, disjoint, exact per size):
  - wrong codes: 0.1 % of the 4 × links bound coded values (one misspelled code per bound property, e.g. `FormOfWayValue/singelCarriageway`), so the codelist value is exactly `0.999`;
  - dangling node references: 0.05 % of the 2 × links `net:startNode`/`net:endNode` point to an id that does not exist in the named file;
  - moved link ends: 0.05 % of the 2 × links ends have their first or last position moved 9 micro-degrees north (about 1.0 m, beyond the 0.5 m tolerance);
  - schema errors: exactly 100 road links carry an attribute the schema does not allow (one validator error each).
- **Expected results:** valid → `passed`, `completed 1`, `passed`, `passed`; defects → schema `failed` with 100 errors, codelist `0.999` with 4 groups of wrong codes, reference resolution `failed` with the dangling count, topology `failed` with the moved ends beyond and the dangling ends not assessable.
- **Per run** (output folder, never committed): `results.json` and `summary.md`; per variant a step file with the figures, written inside the container.
- **Figures:** commit, runner CPUs and memory, the limits seen inside the container, dataset size, files, objects, digest check, generation time, assessment wall time, per check wall time (the engine's own `durationMs`), outcome or value, budget mark, peak memory, planted vs reported counts.

## C) Technical Decisions
- **One shell script is the run, for GitHub and for a local machine.** The workflow only checks out, sets up Java and calls `scripts/performance`; nothing in the workflow decides anything, so a local run and a GitHub run cannot drift apart.
- **Containers hold the limits.** The assessment runs in `docker run --cpus 2 --memory 2g --memory-swap 2g`, so heap, metaspace, threads and buffers all count, as on a real runner. The JVM gets exactly the options of the OFE's own image (`-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError`), and the base image is the OFE's JRE image at the same digest.
- **The data lives in a Docker volume.** Generation, digest check and assessment all run in the same image against a named volume, which is fast on Linux and on Docker Desktop alike (no slow host file sharing). The volume is emptied before the defect variant is generated (AC-10) and removed at the end.
- **Per-check time from the engine itself.** The engine already measures each check's run time and announces it as its `CHECK_FINISHED` event; the run subscribes to that event instead of guessing from outside.
- **Peak memory = container memory without the file cache.** Reading 5 GB fills the page cache, which the kernel counts in the cgroup but reclaims at will; counting it would always show 2 GiB. The run samples the cgroup's memory minus its file cache every 200 ms (what `docker stats` shows) and also reports the kernel's peak including the cache for reference. A memory kill is detected from Docker (`OOMKilled`, exit 137); a JVM out-of-memory exits the JVM (as in the OFE) and fails the run too.
- **Byte-reproducible data.** A small, self-written SplitMix64 hash (not `java.util.Random`, whose algorithm is not guaranteed) decides everything from (seed, region, object), and numbers are written from integers (micro-degrees), never through locale-dependent formatting. Every file depends only on the seed and its own region and type, so files are generated in parallel without changing bytes.
- **Digest check before measuring.** Every generated file's SHA-256 is compared with `datasets.json` before the assessment; a difference stops the run and names the file (AC-8). `verify` regenerates the small size (1,000 links, both variants) and compares its digests, so a generator change cannot pass unnoticed.
- **Scaled proof in verify through the engine.** `PerformanceScaledIT` generates 100,000 links, runs the same four statements in one assessment through the engine harness with the packaged JAR and checks the same expectations as the full run (AC-9). It replaces nothing: the per-check budget tests stay.
- **Budgets mark, they do not fail.** Each check: within ≤ 5 min, "over budget" above; peak memory: within ≤ 1.6 GiB, "over budget" above. The run fails only on `CHECK_TIMEOUT`/`CHECK_FAILED`, a memory kill (container or JVM) or a wrong result (AC-11 to AC-14).
- **Disk check first (EC-1).** Before generating, the script compares the free space of Docker's data root with the recorded dataset size plus 2 GB margin and stops naming both.
- **Local minimum (EC-5).** The script stops if Docker reports fewer than 2 CPUs or less than 3 GiB of memory (2 GiB for the container plus room for Docker itself); a local summary is marked as local and says its timings are not the budget check.

## D) Dependencies
- No new runtime dependency of the plug-in.
- Build tooling: `maven-dependency-plugin` (pinned in `pom.xml`) copies the test-scope libraries into the image.
- Container base image: `eclipse-temurin:21-jre-noble` pinned by digest (the OFE's image); Dependabot watches it.

## E) Backend Needed?
No. A manual GitHub workflow and a local script; nothing is deployed.

## F) Operations
- **New dependencies → health check:** none
- **New state → `state`:** none (the dataset exists only during a run, in a Docker volume that is removed afterwards)
- **New secrets (names only):** none (the workflow uses only the read-only `GITHUB_TOKEN`)
- **Feature flag:** none
- **docs/operations.md:** section 1's performance row, a new section on the performance job (triggers, limits, budgets, reading the summary, local command and minimum resources) and a runbook entry (slow runner → re-run; does not fit → ask with figures)

## Decision Log
- **Decision:** per-check time from the engine's `CHECK_FINISHED` event | **Alternative:** wrapping the checks in timing decorators | **Trade-off:** wrapping would no longer run the plug-in JAR's checks as the engine registers them; the event is the engine's own figure (2026-12-08)
- **Decision:** peak memory without the file cache | **Alternative:** the cgroup's `memory.peak` | **Trade-off:** `memory.peak` includes reclaimable page cache and would always approach 2 GiB; both are reported, the budget uses the first (2026-12-08)
- **Decision:** the OFE's JVM options and base image | **Alternative:** the JVM default (25 % heap) | **Trade-off:** the run measures what an OFE container does; a different JVM setup would measure something no operator runs (2026-12-08)
- **Decision:** a named Docker volume for the data | **Alternative:** a bind mount of a host folder | **Trade-off:** bind mounts are slow on Docker Desktop and would skew local figures; the volume is invisible on the host, which is fine because only the results matter (2026-12-08)
- **Decision:** statements in `.github/workflows/performance-statements.json` | **Alternative:** a separate folder | **Trade-off:** literally next to the workflow as the spec asks; GitHub ignores non-YAML files there (2026-12-08)
- **Decision:** a new design-target layout in `RoadDatasetGenerator`, old overloads untouched | **Alternative:** changing the existing layout | **Trade-off:** the per-check budget tests keep their data and figures; the new layout is the schema-valid one (2026-12-08)
