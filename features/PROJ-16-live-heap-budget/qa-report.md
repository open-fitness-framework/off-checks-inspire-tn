# QA Report: PROJ-16 Live Heap Budget in the Performance Job (#68)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-10 · **Commit:** the head of `factory/68` (see the pull request)

## Result
**Production-ready:** Yes, with the full-size figures still to come from the maintainer's run on this branch (AC-10)
- Acceptance criteria: 10 of 11 verified here; AC-10's full-size figures follow the performance run on this branch (by design, the factory job has no Docker daemon)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0

## Acceptance Criteria
- ✅ AC-1: in-process, `assess` runs `LiveHeap` around the whole assessment and writes the peak live heap (heap in use right after a full garbage collection, in bytes) into `<variant>-assess.json` and the progress file `<variant>-live-heap.json`. Method in `docs/operations.md` section 13 ("How the live heap is taken"). Checked with a real in-process assessment of the scaled valid dataset (100,000 links, 1.5 GiB heap, 2 CPUs): peak live heap 0.04 GiB, 21–22 full collections, all requested by the measurement.
- ✅ AC-2: `LiveHeapTest` starts a JVM with a 1.5 GiB heap and the default collector; the statement keeps 256 MiB alive and allocates and drops at least four times as much. Figure 1.007–1.010 × the kept amount, committed heap 3.4 × the figure. Also checked by hand with Serial (1.09 ×) and Parallel (1.006 ×).
- ✅ AC-3: no JVM option added; `scripts/performance` and the measuring image keep `-XX:MaxRAMPercentage=75` and the default collector. The extra full collections are named in section 13; their effect on the check times at full size follows the run on this branch (note in section 13). At the scaled size: 0.4–0.5 s of requested pauses per assessment, check times within the run-to-run spread of runs without the measurement (two runs each: 28.9/30.2 s against 29.6/29.0 s).
- ✅ AC-4: budget 80 % of `OFE_CHECK_WORKER_MAX_HEAP` of the `runner` service in `deploy/compose.yml` (`WorkerHeapTest`: 1 GiB → 0.8 GiB; off-engine's default 1 GiB when the file sets none); marked "over budget" above, the run still passes (`ReportTest.overBudgetIsMarkedButDoesNotFail`).
- ✅ AC-5: the in-process container peak is shown with "shown, not judged" and without a mark (`ReportTest.theInProcessContainerPeakIsNeverMarked`, 1.61 GiB); a container kill and a JVM out of memory still fail the run (`aKillDuringTheDefectVariantFailsAndNamesIt`, `aJvmOutOfMemoryFails`).
- ✅ AC-6: the runner layout's container peak keeps its 1.6 GiB budget and mark (`theRunnerLayoutKeepsItsContainerBudget`: 1.68 GiB → "⚠️ over budget", `memoryBudget` in `results.json`).
- ✅ AC-7: summary and `results.json` per variant: live heap with budget, mark, worker heap and source, JVM heap limit; container peak labelled "(includes the JVM's committed heap)"; side-by-side table: live heap row with "not measurable (fixed worker JVM)" in the runner column; the budget line names both budgets (`ReportTest`).
- ✅ AC-8: at sizes other than `full` the live heap is shown and marked "not judged" (`theSmallSizeSaysTimesAndMemoryAreNotJudged`; the scaled QA run above shows "0.04 GiB not judged").
- ✅ AC-9: the release notes section shows a "Peak live heap (what the checks keep alive)" row with its mark next to the container peak, both with the summary's labels (`test_release_tn.py`; a test reads the labels from `Report.java`).
- ⏳ AC-10: section 13 and README section 9 explain both memory figures and the earlier 1.6 GiB in-process mark as an effect of the heap limit; both carry the note that the full-size figures and the effect on the check times follow the performance run on this branch (`ReadmeTest.theLiveHeapFiguresAreTheSameInBothDocumentsOrBothPending`). The maintainer starts `performance.yml` on this branch before the merge and replaces the note in both documents.
- ✅ AC-11: `./mvnw -B verify` green on Java 21 (factory job); Java 25 runs in the PR's CI. `scripts/release/tests` green (64 tests) and cover AC-9.

## Edge Cases
- ✅ EC-1: no full collection → "not measured: <reason>", no mark, run judged on its other rules (`aLiveHeapNotMeasuredIsShownWithTheReason`).
- ✅ EC-2: live heap above 80 % with a passing run → only marked (`overBudgetIsMarkedButDoesNotFail`); runbook in section 10 extended.
- ✅ EC-3: another `OFE_CHECK_WORKER_MAX_HEAP` moves the budget, the summary shows the value used (`theBudgetFollowsTheWorkerHeapOfTheComposeFile`, `WorkerHeapTest`).
- ✅ EC-4: JVM out of memory → run fails, the summary shows the live heap from the progress file (`aJvmOutOfMemoryStillShowsThePeakLiveHeapMeasuredUntilThen`).
- ✅ EC-5: one measurement over the whole assessment, so overlapping checks give their combined live data (by construction; stated in section 13).

## Bugs
- None open. Found and fixed during the build: the first method (counting every collection after which the old generation shrank, no extra collections) overstated the live data up to four times with G1, and a fixed 15-second interval for requested full collections sampled too rarely on the scaled dataset; replaced by requested full collections spaced by their own pauses (design decision log).

## Security
- No findings. Test code only; no network, no new process in the plug-in, no dataset contents in the figures or logs (only byte counts, collector names and counts). No secrets.

## Automated Tests
- Unit: `LiveHeapTest` (AC-2 in a child JVM, helpers, EC-1 figures), `WorkerHeapTest`, `ReportTest` (21 tests, 6 new), `ReadmeTest` (AC-10); Python: `scripts/release/tests` (AC-9). E2E: none (the full-size run needs Docker and is started by the maintainer on this branch).

## Screenshots
None: no user interface changes.
