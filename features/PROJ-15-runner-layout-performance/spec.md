# PROJ-15: Performance in the Check Runner's Worker Layout

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-10 (performance at the design target): the job this feature extends: `scripts/performance`, `.github/workflows/performance.yml`, the generator and recorded digests, the statements (`.github/workflows/performance-statements.json`), the result rules, budgets and summary
- PROJ-11 (template guide): `deploy/compose.yml`, the operator example whose runner this feature measures and pins (AC-2, AC-5), README section 9 and its tests (AC-12), the CI rule that a change to `deploy/compose.yml` is not documentation-only
- PROJ-9 (example profile and end-to-end tests): the service path's test gateway, HTTPS data server with a test CA, and the CI job with Docker ("Service path (Docker)")
- PROJ-14 (lean resolution index): without it the design target does not fit 2 GiB
- off-engine 0.2.0 (the version PROJ-9 pins): check workers (off-engine PROJ-20, `checkWorkerMaxHeap`, one worker per Java source a job uses), the job API and HTTPS downloads (off-engine PROJ-12, PROJ-13)
- PROJ-12 (release) builds after this feature: its performance gate then runs both layouts, and its release notes show both (PROJ-12 AC-4)

## User Stories
- As an operator who copies the Compose example, I want its runner settings measured at the design target, so that I know a 2 GiB runner with a 1 GiB check worker really holds the four checks.
- As the maintainer, I want every release to prove the runner layout as well as the in-process run, so that the README's runner sizing is a measured fact and not a calculation.
- As an issuer or operator, I want both layouts' figures side by side, so that I can see what the worker model costs (download, worker start, memory) compared with the CLI.
- As the maintainer (or the factory), I want a broken runner layout to fail a pull request, not only a release.

## Out of Scope
- Measuring or budgeting the `ofe serve` container itself (only the download time is reported)
- Profiles that also use the OFE's built-in checks (a second worker) and PROJ-14's worst-case reference statement in the runner layout; the README keeps them as calculated notes
- The runner layout on Docker Desktop (Windows, macOS); see AC-8
- The full-size runner layout on every pull request or on a schedule
- Verifying and evaluating the runner layout's signed reports with off-core (PROJ-9 does that for the fixtures)
- The memory of the worker and the runner process each, beyond the runner container's memory before the job (AC-3)
- Changing the OFE's defaults, its download limits, or the limits of the example to make a run pass (AC-6)

## Acceptance Criteria

**The runner layout**
- [ ] AC-1: Given a performance run (started by hand, called by the release workflow, or local on Linux), then for each variant, after PROJ-10's in-process assessment of the generated and verified dataset, the same data is assessed a second time through `ofe serve` and `ofe runner`: one job through the job API with the same four statements (PROJ-10 AC-5), the OFE downloading the files over HTTPS from a test data server on the machine's loopback, as in PROJ-9's service path. The data is generated once per variant; at most one variant is on disk at a time, so the job's downloaded copy is deleted before the next variant is generated (PROJ-10 AC-10); the whole run still finishes within PROJ-10's 90 minutes.
- [ ] AC-2: Given the runner layout, then it starts `deploy/compose.yml` itself with the packaged plug-in JAR of the run, its SHA-256 as the allowlist entry, and a test override only for test values (a signing key and gateway key generated at test time, gateway settings, public base URL), networking and the test CA, as PROJ-11 AC-14 does; the runner's limits and settings come from `deploy/compose.yml` and are never copied into the test or the override, so the measured settings are the example's.
- [ ] AC-3: Given a run, then the job summary and the JSON results file show the runner layout per variant, side by side with the in-process layout: the OFE version and the runner settings in effect (CPUs, container memory, runner heap, `checkWorkerMaxHeap`, statements at once); the download time; the job's total time from submission to the issued report; the check worker's start time; each check's run time with its budget mark and its outcome or value; the runner container's memory before the job (the runner idle) and its peak during the job without page cache, with its budget mark (and with page cache for reference); and for the defect variant the planted and reported counts.
- [ ] AC-4: Given the runner layout, then it passes only if, on both variants: no statement ends `CHECK_TIMEOUT` or `CHECK_FAILED` (a worker that runs out of its heap included); the job does not fail with `RUNNER_FAILED`; the runner container is not killed for memory; and the job's outcomes, values and evidence counts equal the expected results of PROJ-10 AC-11 and AC-12. Each check's run time is within budget at most 5 minutes and marked "over budget" above; the runner container's peak memory without page cache is within budget at most 1.6 GiB (80 % of 2 GiB) and marked "over budget" above; marks never fail a run. A performance run passes only if both layouts pass on both variants.
- [ ] AC-5: Given `deploy/compose.yml`, then its runner is limited to 2 CPUs, and it runs at most two statements at once whatever the host's CPU count; the `ofe` service carries no limit of its own, because since OFE 0.3.0 it takes a job's deadline from the runner's settings (off-engine #97; revised 2026-12-10). A comment says that these are the measured settings, why only the runner carries the limit, and that running more statements at once needs a larger worker heap and container; the runner's other settings stay those of PROJ-11 AC-13 (runner process 512 MiB heap, `checkWorkerMaxHeap` 1 GiB, container 2 GiB).
- [ ] AC-6: Given the runner layout cannot fit (a statement times out or fails because its worker ran out of memory, or the runner container is killed for memory), then the factory does not change the limits, the worker heap or the parallelism in `deploy/compose.yml`, the statements or the dataset to make it pass; it asks in its issue with the measured figures and the options (reduce memory in the checks, one statement at a time in the example, or document a larger worker heap and container).

**Local run and CI**
- [ ] AC-7: Given `scripts/performance` on Linux with Docker, then it runs both layouts with the same rules as on GitHub; its summary stays marked as a local run whose timings are not the budget check.
- [ ] AC-8: Given `scripts/performance` on Docker Desktop (Windows, macOS), then it runs the in-process layout as before and skips the runner layout, and the summary says in one line that the runner layout was skipped and why.
- [ ] AC-9: Given the disk check before generating (PROJ-10 EC-1), then it counts the room the runner layout needs as well (the dataset plus the job's downloaded copy), and `docs/operations.md` states the raised local minimum per size.
- [ ] AC-10: Given a pull request that is not documentation-only, then the CI job with Docker runs the performance run at the small size (1,000 links, both variants, both layouts) through `scripts/performance` and fails if a result rule of AC-4 or PROJ-10 AC-11 and AC-12 fails; times and memory are not judged at this size, and its summary says so.

**Documentation and build**
- [ ] AC-11: Given `docs/operations.md`, then the performance job's section describes the runner layout (what it starts, its settings and where they come from, budgets, how to read the summary, the skip on Docker Desktop, disk); section 13's line "Nothing has been measured in the check runner's worker layout" is replaced by a note that the runner layout's figures follow the first GitHub-hosted run on `main`; after that run they are recorded there with date and commit. _(after merge)_
- [ ] AC-12: Given `README.md` section 9, then PROJ-11 AC-10's statement that the runner sizing is calculated and not measured in the runner is replaced: the example's runner (2 CPUs, two statements at once, 512 MiB runner heap, 1 GiB worker heap, 2 GiB container) is measured by the performance job at the design target, with the figures exactly as recorded in `docs/operations.md` section 13, or a note that they follow the first run on `main` while section 13 has none; it says that more CPUs help only together with a larger worker heap and container; the notes on PROJ-14's worst-case statement and on a second worker for built-in checks stay, as calculated. The README tests check that section 9 and section 13 show the same runner-layout figures (or both the pending note).
- [ ] AC-13: Given the summary, then its dataset line names the dataset's seed (the first run on `main` showed `seed ?`).
- [ ] AC-14: Given `./mvnw -B verify` on Java 21 and 25, then the tests of this feature run in it, every check in `.factory/setup.json` is green, and the workflow and scripts pass the `workflows` check (actionlint, shellcheck).

## Edge Cases
- EC-1: The check worker runs out of its 1 GiB heap → its unfinished statements become `CHECK_FAILED`, the job still ends with a report, the run fails (AC-4); the summary names the layout, the variant and the statements; the factory asks (AC-6).
- EC-2: The worker is not ready within 60 s (off-engine PROJ-20) → the job fails with `RUNNER_FAILED`, the run fails, and the summary says so.
- EC-3: Free disk is enough for the dataset but not for the job's downloaded copy → the run stops before generating, naming the free and the needed space (AC-9).
- EC-4: The OFE rejects the download (`DOWNLOAD_TOO_LARGE`, `DOWNLOAD_TIMEOUT`, `BINDING_MISMATCH`) → no check runs in that job, the run fails naming the code and the variant.
- EC-5: The in-process layout fails on a variant → the runner layout still runs on it, so the summary shows both; the run fails.
- EC-6: The runner layout passes on the valid dataset but fails on the defect variant → the run fails; the summary names the variant (as PROJ-10 EC-3).
- EC-7: The OFE pin changes (other runner defaults or a new runner protocol) → the runner layout uses `deploy/compose.yml` as it is; the summary names the OFE version and the settings in effect, so figures are compared only with the same settings.
- EC-8: GitHub's runner is unusually slow → checks or memory may be marked "over budget" without failing; a re-run is the remedy (PROJ-10 EC-7).
- EC-9: The `ofe` service sees more CPUs than the runner (as on GitHub's 4-CPU runner, where it has no CPU limit) → with the shared limit of AC-5 the OFE gives the job's four statements two rounds of the check timeout, as the runner runs them; without it the whole job would get one round (10 minutes), and statements of the runner's second round could end `CHECK_TIMEOUT` although each stayed under its own timeout.

## Technical Requirements (optional)
- One implementation of the run for both layouts and for GitHub, local and CI (`scripts/performance`), as PROJ-10 requires.
- Test keys and certificates are generated at test time; nothing secret is committed. Nothing is fetched from the internet while measuring; the test data server and gateway run on the machine's loopback.
- No new runtime dependency of the plug-in; test-scope tooling only.

## Open Questions
- [ ] _none_

## Product Decisions
- A new feature that extends PROJ-10's job instead of a revision of PROJ-10's spec, whose design and QA report are closed; as PROJ-14 changed PROJ-4, PROJ-7 and PROJ-8 (2026-12-08).
- The real check runner is measured (`ofe serve` and `ofe runner`, data downloaded over HTTPS), not the in-process harness with a 1 GiB heap: only the runner shows the worker's start, the runner process beside it and the download, which an operator's sizing has to cover (2026-12-08).
- Both layouts in every run on the same data, so the release gate proves both ways of running the checks (CLI and `serve`); it adds about 10 to 15 minutes to a run of about 10 (2026-12-08).
- The runner layout uses PROJ-10's budget tiers (5 minutes per check, 1.6 GiB peak) and failure rules; if it does not fit, the factory asks with figures instead of raising limits (2026-12-08).
- The example's runner is pinned to 2 CPUs and two statements at once: unpinned, on a host with more CPUs all four checks would share the 1 GiB worker, about 1.35 GiB of heap measured alone, and fail with `CHECK_FAILED` (2026-12-08).
- The runner layout starts `deploy/compose.yml` itself with a test override for test values only, so the measured settings and the operator example cannot drift apart (2026-12-08).
- Both services of the example carry the limit of two statements at once, not only the runner: off-engine 0.2.0 sets a job's deadline in the `ofe` process from that process's own limit (check timeout × rounds), while the runner runs the statements with its own; PROJ-11's `cpus: 2.0` bounds only the runner, so on a host with more CPUs the job would get one round of 10 minutes (found in the pre-check, 2026-12-08).
- On Docker Desktop the runner layout is skipped: PROJ-9's service path needs host networking for the loopback gateway and data server, and a local run is never the budget check (2026-12-08).
- Build order PROJ-11 → PROJ-15 → PROJ-12, so the first release ships with a measured runner sizing and its notes show both layouts (2026-12-08).
- The CI job with Docker runs both layouts at the small size on every pull request that is not documentation-only, so a broken runner layout fails a pull request and not only a release; budgets stay a full-size check on GitHub (2026-12-08).
- The summary's missing seed (`seed ?`) is fixed in passing, as the summary changes anyway (2026-12-08).
- Revision for OFE 0.3.0 (2026-12-10): off-engine 0.3.0 takes a remote job's deadline from the runner's `checkParallelism` and `checkTimeout` (runner protocol v5, off-engine #97), so the `ofe` service's own limit has no effect and the workaround of carrying it in both services is dropped; the runner keeps the measured limit of two statements at once (AC-5).
