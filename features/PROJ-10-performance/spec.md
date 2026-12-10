# PROJ-10: Performance at the Design Target

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-3 (Plug-in wiring): the engine harness and the packaged JAR
- PROJ-5, PROJ-6, PROJ-7, PROJ-8: the four checks, their scaled budget tests and the shared generator `RoadDatasetGenerator`
- Model for the method: off-catalogue PROJ-10 "Performance at Scale" (run on release, by hand on a branch and locally with Docker; seeded data; tiered budgets) and off-conformance's byte-reproducible generation with a digest check

## User Stories
- As the maintainer, I want every release checked against the PRD's design target (1 million road links, about 5 GB of GML), so that the plug-in keeps the promise it makes to issuers.
- As an issuer or operator, I want to know how long the four checks of a profile take together and how much memory the runner needs, measured within the limits of a real runner, so that I can size my deployment.
- As a developer (or the factory), I want to start the same run by hand on a branch, on GitHub or on my own machine with Docker, so that I can check a change that might affect performance before a release.
- As a reader of the results, I want to be sure that every run measured exactly the same data, so that figures from different runs can be compared.

## Out of Scope
- Running the full job on every pull request or on a schedule; the per-check scaled budget tests (100,000 links) stay the guard in every build
- Parsing the files once for all checks: each check reads them itself, as the SPI requires (no shared state across statements); a job-level shared input would be an off-engine SPI feature
- Running through the `ofe` JAR, `ofe serve` or the check runner (PROJ-9)
- Trends or history across runs, dashboards, alerts
- Comparing local timings with the budget: only a run on a GitHub-hosted runner checks it
- Committing the generated data

## Acceptance Criteria

**Running the job**
- [ ] AC-1: Given the performance workflow (`.github/workflows/performance.yml`) is started by hand for a branch, then it builds the plug-in JAR of that branch, generates and verifies the dataset (AC-6, AC-8), runs the assessment of AC-3 on the valid dataset and then on the defect variant (AC-7), writes the summary (AC-15), and finishes within 90 minutes on a standard GitHub-hosted runner.
- [ ] AC-2: Given the workflow, then it is project-owned, every third-party action is pinned to a full commit SHA with the version as a comment, it has `permissions: contents: read` and nothing more, and it can be called by the release workflow of PROJ-12, which runs it before anything is published.
- [ ] AC-3: Given a dataset, then the four checks run in **one assessment** through the engine harness (the packaged plug-in JAR from a plug-in directory, `off-engine-core`), with one statement per check (the parameters of AC-5), the OFE's default check timeout of 10 minutes and the OFE's default parallelism (the number of CPUs, so two checks at a time).
- [ ] AC-4: Given an assessment, then it runs in a container limited to 2 CPUs and 2 GiB of memory in total (heap, metaspace, threads and buffers together), so that a run that only fits with more memory fails here as it would on a real runner.
- [ ] AC-5: Given the statements, then they are: schema conformity with the TN Road bundle and both entry schemas; codelist conformance with bindings for the four coded properties of the dataset; reference resolution for `net:startNode`, `net:endNode` (target `tn-ro:RoadNode`) and `net:element`; link–node geometry with `tn-ro:RoadLink`, `tn-ro:RoadNode` and a tolerance of `"0.5"` m. The statements are recorded in the repository next to the workflow.

**Dataset**
- [ ] AC-6: Given a run, then the valid dataset is generated at run time by `RoadDatasetGenerator` from a fixed seed: 1,000,000 `tn-ro:RoadLink` with ETRS89 (EPSG 4258) centrelines of 12 positions on average, about 850,000 `tn-ro:RoadNode`, and per link a `tn-ro:FormOfWay`, a `tn-ro:RoadSurfaceCategory`, a `tn:TrafficFlowDirection` and a `tn:AccessRestriction` with valid codes and `net:networkRef` references; every object with an `inspireId`; about 5 GB in total, in at most 100 files split by feature type and region; references written as `file#id`.
- [ ] AC-7: Given the defect variant, then it is the same dataset with defects planted deterministically: 0.1 % of the coded values wrong, 0.05 % of the node references dangling, 0.05 % of the link ends 1 m away from their node, and exactly 100 schema errors. The expected counts of every defect are recorded with the digests (AC-8).
- [ ] AC-8: Given a generated dataset, then the SHA-256 of every file equals the value recorded in the repository for that size, seed and variant, before anything is measured; a difference fails the run and names the file. A test regenerates a small recorded configuration (at least 1,000 links, both variants) and compares its digests in every `verify`, so a change to the generator cannot silently change what the full run measures. The recorded digests change only together with the generator, in the same PR.
- [ ] AC-9: Given the scaled size (100,000 links, both variants), when the four checks run in `verify`, then the valid dataset gives `earl:passed` for the three tests and `completed` with value `1` for codelist conformance, and the defect variant gives exactly the planted counts; so the generator's data is valid against the TN Road bundle and every check.
- [ ] AC-10: Given the runner's disk, then at most one dataset variant is on disk at a time: the valid dataset is deleted before the defect variant is generated.

**Results and budgets**
- [ ] AC-11: Given the valid dataset, then the run passes only if: no check reports `CHECK_TIMEOUT` or fails with `CHECK_FAILED`; the container is not killed for memory; the three tests give `earl:passed` and codelist conformance gives `completed` with value `1`.
- [ ] AC-12: Given the defect variant, then the run passes only if, under the same limits, the three tests give `earl:failed`, codelist conformance gives exactly `0.999`, every count in the evidence equals the planted count, the listed groups and occurrences respect the default caps, and no check times out or runs out of memory.
- [ ] AC-13: Given each check's wall time, then it is within budget at most 5 minutes (half the OFE's deadline, as margin for slower machines), marked "over budget" in the summary above 5 and up to 10 minutes, and beyond that the OFE has already recorded `CHECK_TIMEOUT` and the run fails (AC-11).
- [ ] AC-14: Given the container's peak memory over the assessment, then it is within budget at most 1.6 GiB (80 % of the limit), marked "over budget" above that, and the run fails if the container is killed for memory. _(Revised by PROJ-16: in-process, the container peak is shown without a mark, and the peak live heap is judged at 80 % of the worker heap of `deploy/compose.yml` instead.)_
- [ ] AC-15: Given a run, then the job summary and a JSON results file (a workflow artifact kept for 30 days) show: the commit, the runner's CPUs and memory, the dataset size, files, objects and digest check, the generation time, the whole assessment's wall time, each check's wall time, outcome or value and budget mark, the container's peak memory, and for the defect variant the planted and reported counts side by side.
- [ ] AC-16: Given the assessment cannot fit the limits (a check times out, or the container is killed for memory), then the factory does not change the limits, the parallelism or the dataset to make it pass; it asks in its issue with the measured figures and the options (reduce memory or time in the checks, document parallelism 1 for 2 GiB runners, or document a larger runner limit).

**Local run**
- [ ] AC-17: Given a machine with Docker (Docker Desktop on Windows and macOS included) and the resources documented in `docs/operations.md`, when the documented command (`scripts/performance`) is run in a working copy, then it builds the plug-in JAR from the working copy and runs the same generation, digest check, assessment, limits and result rules as AC-1, writing the summary and the JSON results to files. It accepts a smaller size for quick checks (with its recorded digests); its summary is marked as a local run with the machine's CPUs and memory and says that its timings are not the budget check, which only a GitHub-hosted run makes.

**Documentation and build**
- [ ] AC-18: Given `docs/operations.md`, then it describes the performance job (triggers, limits, budgets, how to read the summary, the local command and its minimum resources), and section 1's performance row matches it; after the first GitHub-hosted run on `main`, its measured figures are recorded there with the date and commit. _(after merge)_
- [ ] AC-19: Given `./mvnw -B verify` on Java 21 and 25, then the tests of this feature (AC-8, AC-9) run in it, every check in `.factory/setup.json` is green, and the workflow passes the `workflows` check (actionlint, shellcheck for the scripts).

## Edge Cases
- EC-1: The runner has less free disk than the dataset needs → the run fails before generating, naming the free and needed space.
- EC-2: A check finishes within its deadline but the assessment as a whole takes longer than the sum of the budgets because two checks share two CPUs → only each check's own time is budgeted; the whole assessment's time is reported.
- EC-3: The container is killed while the defect variant runs, but not with the valid dataset → the run fails (AC-12); the summary says which variant.
- EC-4: The generator is changed on purpose (e.g. more realistic geometry) → the recorded digests and expected counts change in the same PR, and the summary of the next run shows the new dataset size.
- EC-5: A local run on a machine with fewer than 2 CPUs or less than 2 GiB for Docker → the script stops with the documented minimum instead of producing misleading figures.
- EC-6: A run is started on a branch whose generator differs from `main` → it uses that branch's generator and recorded digests; the summary names the commit.
- EC-7: GitHub's runner is unusually slow → checks may be marked "over budget" without failing; a re-run is the remedy, documented in the runbook.

## Technical Requirements (optional)
- The workflow and `scripts/performance` share one implementation of the run, so a local run and a GitHub run cannot drift apart.
- The container image for the assessment contains only a JRE, the packaged plug-in JAR, the test harness and the vendored artifacts; nothing is downloaded while measuring.
- No new runtime dependency of the plug-in; test-scope tooling only.

## Open Questions
- [ ] _none_

## Product Decisions
- The four checks run in one assessment with the OFE's default parallelism, as an issuer runs a profile; each check still reads the files itself, because the SPI forbids shared state across statements (2026-12-08).
- The limits are enforced by the operating system (a container of 2 CPUs and 2 GiB in total), not only by JVM flags, so that non-heap memory counts as on a real runner (2026-12-08).
- If the assessment does not fit, the factory asks with figures instead of changing limits, parallelism or data (2026-12-08).
- The dataset is generated by our own `RoadDatasetGenerator` at the design target, valid against every check, plus a defect variant with planted defects and exact expected counts, so evidence handling is proven at full size too. No OFF repository has a GML generator to reuse (2026-12-08).
- Method adopted from off-catalogue's PROJ-10: run on release (PROJ-12), by hand on a branch, locally with Docker under one command; seeded data, never committed; tiered budgets (within, marked "over budget", fail) (2026-12-08).
- Method adopted from off-conformance: generation is byte-reproducible and verified by recorded digests before every run, so all runs measure the same bytes (2026-12-08).
- Budgets: 5 minutes per check (half the deadline) and 1.6 GiB peak (80 % of the limit) are the targets; above them a run is marked, it fails only on `CHECK_TIMEOUT`, a memory kill or wrong results (2026-12-08).
- PROJ-4's target of about 200 seconds per reading pass is not measured on its own: a check's reading is not visible from outside, and the per-check budget covers it (2026-12-08).
