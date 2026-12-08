# Design: PROJ-15 Performance in the Check Runner's Worker Layout

**Spec:** [spec.md](spec.md)

## A) Components
```
scripts/performance                       still THE one implementation of a run; per variant now:
|                                         generate -> in-process assessment (unchanged) -> runner layout
|                                         -> next variant. Decides once per run whether the runner
|                                         layout runs (Linux Docker with Compose) or is skipped
|                                         (Docker Desktop, AC-8); raises the Docker memory minimum
|                                         and the disk check when it runs (AC-9)
+-- runner layout, per variant            1. starts the measuring image as a helper container on the
|                                            host network ("runner" command): test gateway + HTTPS
|                                            data server over the read-only dataset volume
|                                         2. starts deploy/compose.yml + the test override with the
|                                            run's JAR, its SHA-256 as the allowlist entry and a
|                                            signing key generated with the OFE image (AC-2)
|                                         3. streams the `ofe` service's JSON log into a file
|                                         4. tells the helper the runner container's id; waits for it
|                                         5. records Docker's view of the runner container (OOMKilled,
|                                            restarts), keeps both services' logs, `compose down -v`
|                                            (deletes the job's downloaded copy, AC-1)
|
scripts/performance-image/
+-- Dockerfile                            unchanged
+-- compose.runner-layout.yml             NEW test override: test values (issuer, gateway, public
                                          base URL, evidence base URL), host network for `ofe`, test
                                          CA, faster health polling. No limits, heaps or parallelism.

src/test/java/.../tn/performance/
+-- PerformanceMain                       new command `runner`; `generate` takes how many copies
|                                         of the dataset must fit (1, or 2 with the runner layout)
+-- RunnerLayoutRun          NEW          the helper: serves gateway + data, waits for the services,
|                                         samples the runner container's memory (idle, then during
|                                         the job), submits ONE job with the four statements and a
|                                         file list of the dataset (manifest snapshot over HTTPS),
|                                         polls it, fetches report and evidence, judges the records
|                                         with PROJ-10's Expectations, reads the figures from the
|                                         OFE's log; writes <variant>-runner.json
+-- OfeLog                   NEW          reads the OFE's JSON log lines of one job: OFE version,
|                                         parallelism and timeout in effect, download span and bytes,
|                                         worker start, each statement's run time, job status/code
+-- RunnerSettings           NEW          the runner settings in effect, read from `docker compose
|                                         config` of the started project (never copied, AC-2)
+-- MemorySampler                         now also samples another cgroup (the runner container's,
|                                         through the host's cgroup tree mounted read-only) and
|                                         counts the cgroup's OOM kills
+-- Report                                the runner layout per variant beside the in-process layout
                                          (AC-3), its result rules (AC-4), the skip line (AC-8), the
                                          seed (AC-13), the small-size note (AC-10)

src/test/java/.../tn/e2e/TestGateway, TestHttps    made public; TestHttps can stream a whole
                                                   directory with several threads (5 GB, not in memory)
src/test/java/.../tn/plugin/EngineHarness          Evidence gets a public constructor (records from a
                                                   job report are judged like the harness's)

deploy/compose.yml                        runner and `ofe`: OFE_CHECK_PARALLELISM "2", comment (AC-5)
.github/workflows/ci.yml                  "Service path (Docker)": also `scripts/performance --size small`
README.md section 9, docs/operations.md section 13, CHANGELOG.md     AC-11, AC-12
tests: ReportTest, OfeLogTest, RunnerSettingsTest, ComposeExampleTest, ReadmeTest
```

## B) Data Model
Nothing is stored beyond a run. New step files in the output folder, per variant:
- `<variant>-runner.json` (written by the helper): settings in effect, OFE version, job id, status and problem code, download time and bytes, worker start time(s), job time (submission → issued report, from the job resource's times and as the client saw it), per statement its run time, budget mark and result, idle and peak memory of the runner container (without and with page cache), its OOM-kill count, planted vs reported counts, problems, verdict.
- `<variant>-runner-container.json` (written by the script): Docker's `OOMKilled`, restart count and state of the runner container, and whether `compose up` succeeded.
- `<variant>-runner-ofe.log`, `<variant>-runner-runner.log`: the services' logs (the OFE never logs record contents or evidence).
- `runner-compose.json`: `docker compose config` of the started project, the source of the settings.
- `run.json` gains `runnerLayout` (`run` or the reason it was skipped).

`results.json` per variant gains `runnerLayout` beside the existing in-process figures; the summary shows them side by side.

## C) Technical Decisions
- **The example as it is.** The script starts exactly `deploy/compose.yml` with one override that holds only test values, networking and the CA. The runner's CPUs, memory, heaps and parallelism are read back from `docker compose config` of the started project, so the summary names what was really in effect, and nothing is copied into the test.
- **Evidence base URL in the override.** To compare every count of the evidence with the planted defects, the job's evidence must be fetchable: the override sets `OFE_EVIDENCE_BASE_URL` below the test public base URL, so `ofe serve` serves the evidence files. It is a test value like the public base URL; it changes nothing in the runner.
- **One helper container on the host network.** The `ofe` service already uses the host network in the test override (as in PROJ-9/PROJ-11); a helper from the measuring image serves the gateway's JWKS and the dataset over HTTPS on loopback, straight from the read-only dataset volume. The helper needs no Docker access: the script tells it the runner container's id through a file in a shared work folder.
- **Runner memory from its cgroup.** The helper mounts the host's cgroup tree read-only and samples the runner container's cgroup every 200 ms with PROJ-10's sampler (memory without page cache for the budget, with it for reference). The idle figure is taken right before submission; the peak from submission to the end of the job. The cgroup's own OOM-kill counter catches a worker killed for memory, Docker's `OOMKilled`/restart count a killed runner process.
- **Figures from the OFE's own log.** Download time (first `download.started` to last `download.finished`), the worker's start (`runner.worker_started`), each statement's run time (`check.finished`, the runner's figure) and the OFE version (`service.started`) come from the OFE's JSON log, filtered by the job id. The job time comes from the job resource (`createdAt` → `finishedAt`).
- **Same result rules.** The report's records are turned into the harness's record form with their evidence bytes and judged by PROJ-10's `Expectations`; in addition the job must succeed (not `RUNNER_FAILED`, no download problem), no OOM kill, no runner restart. Budgets (5 min per check, 1.6 GiB peak) mark only. A run passes only if both layouts pass on both variants.
- **One variant on disk.** The downloaded copy lives in the project's `jobs` volume; the OFE deletes it after the job, and `compose down --volumes` removes the volume before the next variant is generated. The disk check counts the dataset twice plus the margin when the runner layout runs.
- **Skip on Docker Desktop.** Detected from `docker info` (operating system "Docker Desktop") or a non-Linux host: no host networking for the loopback gateway and data server. The summary says so in one line; the in-process layout runs as before. A Linux host without `docker compose` stops the run (environment problem, exit 2).
- **Memory minimum.** With the runner layout, Docker needs room for the 2 GiB runner, `ofe serve` and the helper at once: the local minimum becomes 4 GiB (3 GiB when skipped).
- **CI.** The "Service path (Docker)" job additionally runs `scripts/performance --size small` (both variants, both layouts) and fails on a failed result rule; its summary says times and memory are not judged at this size.

## D) Dependencies
None new. Test code only; `docker compose` (v2.24 or later, for `!reset`/`!override`) is already required by PROJ-11's tests.

## E) Backend Needed?
No. A script, test-scope Java and a CI step; nothing is deployed.

## F) Operations
- **New dependencies → health check:** none
- **New state → `state`:** none (Docker volumes of one run, removed at its end)
- **New secrets (names only):** none; signing key, gateway key and test CA are generated at test time
- **Feature flag:** none
- **docs/operations.md:** section 13 describes the runner layout, its settings and where they come from, budgets, reading the summary, the skip on Docker Desktop, the raised local minimums; the pending note replaces "Nothing has been measured in the check runner's worker layout"

## Decision Log
- **Decision:** a helper container from the measuring image serves gateway and data | **Alternative:** a Java process on the host | **Trade-off:** the dataset lives in a Docker volume (PROJ-10, fast on every machine); the helper reads it in place instead of copying 5 GB out (2026-12-08)
- **Decision:** the script runs Compose, the helper runs the job | **Alternative:** mounting the Docker socket into the helper | **Trade-off:** no Docker CLI or socket in the measuring image; a file handshake is enough (2026-12-08)
- **Decision:** runner memory from the cgroup mounted read-only | **Alternative:** `docker stats` polling | **Trade-off:** `docker stats` takes about a second per sample and would miss short peaks; the cgroup gives the same figure as the in-process layout every 200 ms (2026-12-08)
- **Decision:** `OFE_EVIDENCE_BASE_URL` set in the test override | **Alternative:** judge only outcomes and values | **Trade-off:** AC-4 demands the evidence counts; the setting is a test value and does not touch the runner (2026-12-08)
- **Decision:** a new override file next to the measuring image | **Alternative:** reuse PROJ-11's `compose.example-test.yml` | **Trade-off:** the performance run needs the evidence base URL, which PROJ-11's test does not; keeping the two apart leaves PROJ-11's test as it is (2026-12-08)
