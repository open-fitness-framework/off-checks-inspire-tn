# PROJ-16: Live Heap Budget in the Performance Job

**Status:** Planned
**Created:** 2026-12-10

## Dependencies
- PROJ-10 (performance job, in-process layout): the engine harness `PerformanceMain` in the measuring container, the container's peak memory, the budgets and the summary; this spec revises its AC-14
- PROJ-15 (runner layout): the runner settings read from `deploy/compose.yml` (`checkWorkerMaxHeap`), the side-by-side table, and the runner container's own memory budget (AC-4), which stays
- PROJ-12 (release): the release notes section, which quotes the performance figures of the release run
- README section 9 and `docs/operations.md` section 13 as of #65 (the figures with OFE 0.3.0)

## Background
The in-process layout runs the engine harness with the OFE image's defaults (`-XX:MaxRAMPercentage=75`, so a 1.5 GiB heap in the 2 GiB container), and PROJ-10 AC-14 judges the container's peak memory at 1.6 GiB. The JVM grows its heap toward the maximum under the checks' allocation rate, whatever the checks keep alive. So the peak lands at the heap limit plus about 0.11 GiB: 1.57 to 1.61 GiB in the last runs, a mark that flips on noise ([run 48502676144](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48502676144): 1.61 GiB on the defect variant). Meanwhile the runner layout runs the same four checks, two at once, in a check worker with a 1 GiB heap (container peak 1.06 GiB), and PROJ-14 measured each resolution check alone under 0.4 GiB. The figure that matters for sizing is how much the checks keep alive, set against the worker heap operators deploy with.

## User Stories
- As the maintainer, I want the in-process memory figure to show what the checks keep alive, not how far the JVM grew its heap, so that a mark means the checks need more memory and not that the garbage collector was lazy.
- As an operator sizing the runner of `deploy/compose.yml`, I want to see how close the checks' live data comes to the check worker's heap, so that I know when to raise `checkWorkerMaxHeap` and `mem_limit` before a worker runs out.
- As a reader of a performance summary or release notes, I want each memory figure to say what it measures, so that I don't mistake committed heap for need.

## Out of Scope
- Changing the in-process harness's heap limit or garbage collector to make a figure smaller (it keeps the OFE image's defaults, PROJ-10)
- The live heap of the runner layout's check worker: its JVM options are fixed by the OFE (attach mechanism and perf data off) and cannot be instrumented; the runner container's peak and its budget (PROJ-15 AC-4) stay as they are
- Live heap per check: two checks share one JVM at a time, so the figure is for the assessment as a whole
- Reducing the checks' memory: nothing measured so far calls for it
- Trends across runs, dashboards, alerts (as PROJ-10)
- Judging memory at the small size in CI (as PROJ-15: shown, not judged)

## Acceptance Criteria

**The live heap figure**
- [ ] AC-1: Given an in-process assessment (PROJ-10), then the run records the **peak live heap**: the largest amount of heap still in use right after a garbage collection that reclaimed old objects, over the whole assessment, in bytes. It measures what the checks keep alive, not the heap the JVM has committed. How it is taken is the factory's design, documented in `docs/operations.md` section 13.
- [ ] AC-2: Given a test in `./mvnw -B verify` that runs the harness's live heap measurement around a statement that keeps a known amount of data alive (at least 256 MiB) while it allocates and drops several times that amount, then the recorded peak live heap is at least the amount kept alive and at most 25 % above it, while the JVM's committed heap is above both; so the figure follows the data kept alive and not the committed heap.
- [ ] AC-3: Given the measurement, then the harness JVM keeps its heap limit (`-XX:MaxRAMPercentage=75`) and its default garbage collector. Anything the measurement adds (a JVM option, extra collections) is named in `docs/operations.md` section 13; its effect on the check times is stated there from the full run of AC-10, compared with [run 48502676144](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48502676144), the last full run without the measurement (same OFE 0.3.0).

**Budget and marks**
- [ ] AC-4: Given the peak live heap of a full-size run, then it is **within budget at most 80 % of the `checkWorkerMaxHeap` of `deploy/compose.yml`** (today 0.8 GiB of 1 GiB; off-engine's default 1 GiB if the file sets none) and marked "over budget" above it. The mark never fails a run.
- [ ] AC-5: Given the in-process container's peak memory, then it is still recorded and shown, without a budget mark (this revises PROJ-10 AC-14), and the run still fails if the container or the JVM runs out of memory (PROJ-10 AC-11, AC-12).
- [ ] AC-6: Given the runner layout, then its container peak and budget (PROJ-15 AC-4: at most 1.6 GiB, marked above) are unchanged.

**Where it is shown**
- [ ] AC-7: Given a run, then the job summary and the JSON results file show, for each variant in the in-process layout: the peak live heap with its budget and mark, the heap limit the JVM had, and the container's peak memory labelled as including the JVM's committed heap; in the side-by-side table of PROJ-15 the in-process column shows the peak live heap and the runner column says "not measurable (fixed worker JVM)". The summary's budget line names both memory budgets: live heap at 80 % of the worker heap in-process, container peak at 1.6 GiB in the runner layout.
- [ ] AC-8: Given a small-size run (CI or local), then the peak live heap is shown and not judged, as the other times and memory at that size (PROJ-15).
- [ ] AC-9: Given a release run, then the release notes section (PROJ-12) shows the in-process peak live heap next to the existing peak memory figures, with the same labels as the summary.

**Documentation and figures**
- [ ] AC-10: Given `docs/operations.md` section 13 and README section 9, then they explain the two memory figures in a few sentences (live heap: what the checks keep alive, judged against the worker heap; container peak: what the container used, which in-process follows the 1.5 GiB heap limit), and explain the 1.6 GiB in-process container mark of earlier runs as an effect of the heap limit, not of the checks. Where the full-size peak live heap and AC-3's effect on the check times go, both documents say that they follow the performance run on this pull request's branch; the README tests accept that note in both documents or the same figures in both, never one of each. _(before merge, by the maintainer: the factory's job has no Docker daemon and starts no workflows, so once the factory hands the pull request over, the maintainer starts `performance.yml` on its branch; that run's figures, with date, commit and run link, replace the note in the same pull request)_
- [ ] AC-11: Given `./mvnw -B verify` on Java 21 and 25, then the tests of this feature (AC-2 among them) run in it, and every check in `.factory/setup.json` is green; `scripts/release/tests` cover AC-9.

## Edge Cases
- EC-1: No qualifying garbage collection happens during an assessment (possible at the small size) → the peak live heap is "not measured", with the reason in the summary; there is no mark, and the run is judged on its other rules.
- EC-2: The peak live heap is above 80 % of the worker heap but the in-process run passes (its heap is 1.5 GiB) → marked "over budget" only. It is the early warning that the runner layout's 1 GiB worker is getting tight; the runbook in section 10 treats it like the other marks (a trend to look at, never a reason to change limits to pass).
- EC-3: `deploy/compose.yml` sets a different `OFE_CHECK_WORKER_MAX_HEAP` → the budget follows it (80 % of the new value), and the summary shows the value it used.
- EC-4: The JVM runs out of heap in-process → the run fails as today (PROJ-10); the summary still shows the peak live heap measured until then, if any.
- EC-5: Two checks that keep much alive overlap (today reference resolution and link–node geometry, for about a minute) → the figure is their combined live data, which is what the shared worker heap has to hold as well.

## Technical Requirements (optional)
- The measurement lives in the performance harness (test code), not in the plug-in: the plug-in JAR and its checks do not change.
- No dataset contents in the figures or logs (project rule).

## Open Questions
- [ ] _none_

## Product Decisions
- The budget judges live heap, not committed memory (2026-12-10): with the OFE image's default heap of 75 % of the container, the in-process container peak always lands near 1.6 GiB, whatever the checks need (1.57 to 1.61 GiB in the last runs), so its mark reported noise. Lowering the harness heap to 1 GiB was rejected, because the in-process layout would no longer show an OFE container with image defaults (PROJ-10's decision). Raising the 1.6 GiB budget alone would only have hidden the noise.
- Budget at 80 % of the worker heap of `deploy/compose.yml` (2026-12-10): the same 80 % rule as the container budget, tied to the heap operators actually deploy with, so the mark warns before the runner layout's worker is full. 100 % of the worker heap (no early warning) and 80 % of the in-process 1.5 GiB heap (silent while the deployed worker is already tight) were rejected.
- The in-process container peak is shown without a mark (2026-12-10): it stays visible and a memory kill still fails the run, but a mark that follows the heap limit is noise. The runner layout keeps its container budget, as its peak does follow the worker heap there.
- Full-run figures land in the factory's pull request before the merge, from a run the maintainer starts (2026-12-10), so that the change and its measured figures land together; for #64 the full run finished after the merge and its figures followed in #65. The factory's job has no Docker daemon and has never started a workflow (PROJ-15's QA report), so the factory leaves a note in both documents and the maintainer starts `performance.yml` on its branch. Recording the figures after the merge in a follow-up pull request (as PROJ-10 AC-18 and PROJ-15 AC-11 did) was rejected.
