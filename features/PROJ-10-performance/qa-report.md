# QA Report: PROJ-10 Performance at the Design Target (#28)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-08 · **Commit:** `855f0de` (implementation) plus the documentation of the known shortfall

## Result
**Production-ready:** Yes as a measuring job, by the project owner's decision (issue #28, option B). The design target itself does **not** fit 2 GiB yet; the job reports that honestly.
- Acceptance criteria: 14 of 19 proven in the factory job; AC-11, AC-12, AC-14 and AC-16 cannot pass at the design target until the memory work lands (AC-16 was followed: the factory asked instead of changing limits); AC-1 and AC-18's figures need a GitHub-hosted run on `main`
- Bugs: Critical 0 · High 1 (known, accepted: B-1) · Medium 0 · Low 0

## Acceptance Criteria
- ⏳ AC-1: workflow builds, generates, verifies and runs both variants; dispatch is only possible once `performance.yml` is on `main` (GitHub: "workflow not found on the default branch"). The same `scripts/performance` steps were run in the factory job with the full size up to the memory failure.
- ✅ AC-2: project-owned, actions pinned to full SHAs with version comments, `permissions: contents: read`, `workflow_dispatch` + `workflow_call`; actionlint green.
- ✅ AC-3: one assessment through the engine harness with four statements, default 10-minute timeout, parallelism = CPUs (the harness no longer hardcodes 1 and uses the directory without copying).
- ✅ AC-4: container `--cpus 2 --memory 2g --memory-swap 2g --network none`, OFE JVM options.
- ✅ AC-5: statements recorded in `.github/workflows/performance-statements.json` (`StatementsFileTest`).
- ✅ AC-6: full valid dataset generated in the factory job: 1,000,000 links, 5.05 GB in 97 files, EPSG 4258, `inspireId`s, `file#id` references, schema-valid.
- ✅ AC-7: defect variant with planted defects; expected counts recorded with the digests (`ExpectationsTest`).
- ✅ AC-8: digests per file recorded in `src/test/resources/performance/datasets.json`; `DatasetDigestsTest` regenerates 1,000 links (both variants) in every `verify`.
- ✅ AC-9: `PerformanceScaledIT` (100,000 links, both variants): passed, passed, passed and `1`; defect variant `failed`, `0.999`, every count as planted.
- ✅ AC-10: the volume is emptied before each variant is generated.
- ❌ AC-11: at the design target the JVM runs out of memory at a 1.5 GiB heap (see B-1).
- ❌ AC-12: not reached at the design target for the same reason (B-1); correct at the scaled size (AC-9).
- ✅ AC-13: all check times well within 5 minutes (64–139 s, each check alone); marks tested in `ReportTest`.
- ❌ AC-14: peak memory exceeds the limit (B-1); the "over budget" mark and the failure on a memory kill are tested in `ReportTest`.
- ✅ AC-15: summary and `results.json` with all required figures (`ReportTest`); artifact kept 30 days.
- ✅ AC-16: limits, parallelism and data unchanged; the factory asked with figures and options; the human chose option B.
- ✅ AC-17: `scripts/performance` with `--size full|scaled|small`, marked as a local run, minimum resources checked (shellcheck green; the job image has no Docker daemon, so it was not run end to end here).
- ⏳ AC-18: section 13 of `docs/operations.md` describes the job and records the known shortfall; GitHub-hosted figures follow after the first run on `main` _(after merge)_.
- ✅ AC-19: `./mvnw -B verify` and the `workflows` check green.

## Edge Cases
- ✅ EC-1: free-disk check before generation, naming free and needed space.
- ✅ EC-2: only per-check time is budgeted; the whole assessment's time is reported.
- ✅ EC-3: the failure section names the variant (`ReportTest`).
- ✅ EC-4: digests and counts change only with the generator; `DatasetDigestsTest` fails otherwise.
- ✅ EC-5: the script stops below 2 CPUs / 3 GiB for Docker.
- ✅ EC-6: the run uses the branch's generator and digests; the summary names the commit.
- ✅ EC-7: "over budget" without failure; re-run documented in the runbook.

## Bugs
- **B-1 (High, known and accepted):** the design target does not fit 2 GiB. Steps: run the full valid dataset with the OFE JVM options (1.5 GiB heap). Expected: all four checks pass under 1.6 GiB. Actual: reference resolution (live heap up to 1.62 GiB) and link–node geometry (up to 1.79 GiB) each run out of memory alone; all four together also. Cause: the shared object index of PROJ-4. Follow-up: a separate spec for a lean resolution index (decision in issue #28).

## Security
- No findings. Nothing is downloaded while measuring (`--network none`); no secrets; the harness generates its signing key at test time; no attribute values in logs or evidence.

## Automated Tests
- Unit: `DatasetDigestsTest`, `ExpectationsTest`, `ReportTest`, `StatementsFileTest` · Integration: `PerformanceScaledIT` · Workflows: actionlint and shellcheck
