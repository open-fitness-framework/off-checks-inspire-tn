# Design: PROJ-16 Live Heap Budget in the Performance Job

**Spec:** [spec.md](spec.md)

## A) Components
```
src/test/java/.../tn/performance/
+-- LiveHeap                 NEW   the live heap measurement of the harness JVM: listens to the JVM's
|                                  own notifications after each garbage collection; a collection
|                                  counts when the old generation holds less after it than before
|                                  (it reclaimed old objects); the figure is the heap in use right
|                                  after it, without the eden space (new objects not yet judged);
|                                  keeps the largest one, the number of counted collections, and
|                                  writes its figures to a progress file after each counted one
+-- LiveHeapProbe            NEW   the child JVM of the AC-2 test: keeps a known amount alive while
|                                  it allocates and drops several times that amount, with LiveHeap
|                                  around it; prints one line with the figures
+-- WorkerHeap               NEW   the checkWorkerMaxHeap of deploy/compose.yml (the runner service's
|                                  OFE_CHECK_WORKER_MAX_HEAP), read as text; off-engine's default
|                                  1 GiB when the file sets none (EC-3)
+-- PerformanceMain                `assess` runs LiveHeap around the assessment and writes its
|                                  figures into <variant>-assess.json (progress: <variant>-live-heap.json);
|                                  `report OUT [COMPOSE]` takes deploy/compose.yml for the budget
+-- Report                         in-process: live heap with budget (80 % of the worker heap) and
                                   mark, the heap limit, the container peak without a mark; side-by-side
                                   table and budget line; "not judged" below the full size
scripts/performance                copies deploy/compose.yml into the measuring image and hands it
                                   to `report`
scripts/release/release_tn.py      notes section: the live heap row and the summary's labels (AC-9)
README.md section 9, docs/operations.md sections 10 and 13, CHANGELOG.md     AC-10
tests: LiveHeapTest (AC-2), WorkerHeapTest, ReportTest, ReadmeTest, test_release_tn.py
```

## B) Data Model
Nothing is stored beyond a run.
- `<variant>-assess.json` gains `liveHeap`: peak live heap in bytes (or -1), the number of counted collections, the collector names, the method, the heap limit (`maxHeapBytes`), and the reason when nothing was measured (EC-1).
- `<variant>-live-heap.json` (new progress file): the same figures, rewritten after each counted collection, so a JVM that runs out of memory still leaves the peak measured until then (EC-4).
- `results.json` per variant: `liveHeap` with peak, budget bytes, worker heap and where it came from, mark (`within`, `over budget`, `not judged` below the full size, `not measured`), heap limit; `memory` keeps the container figures, now with a label and the mark `not judged` (shown only); the runner layout's `memoryBudget` is unchanged.

## C) Technical Decisions
- **Live heap from the JVM's own collection reports.** Every collector announces each collection with the memory of each heap area before and after it. A collection that leaves less in the old generation than before has reclaimed old objects (G1's remark and mixed collections, a full collection); what is still in use right after it, minus the eden space, is what the program keeps alive at that moment plus objects not yet reclaimed. Young-only collections never reclaim old objects and are ignored, so the figure no longer follows how far the JVM grew its heap.
- **Nothing added to the JVM.** No JVM option, no extra or forced collection: a listener is all. The harness keeps `-XX:MaxRAMPercentage=75` and the default collector. Section 13 says so; the effect on the check times comes from the full run on the branch (AC-3, AC-10).
- **The whole assessment, one figure.** The measurement starts before the engine harness loads and stops after the report is verified; two checks share the JVM, so the figure is their combined live data (EC-5).
- **Budget from deploy/compose.yml.** 80 % of the runner's `OFE_CHECK_WORKER_MAX_HEAP` as written in the file the operators deploy; read as text, since the measuring image carries no YAML library. The summary names the value and its source.
- **AC-2 in a child JVM.** The test starts a JVM with a 1.5 GiB heap (as in-process) and the default collector, keeps 256 MiB alive and allocates and drops at least four times as much, partly as medium-lived data that reaches the old generation, until the measurement has seen a counted collection. A child JVM keeps the figure free of the other tests' data, as PROJ-14's budget tests do.
- **Marks.** Live heap: within ≤ 80 % of the worker heap, "over budget" above; never fails. The in-process container peak: shown, no mark; a memory kill still fails. The runner layout's container budget (1.6 GiB) stays.

## D) Dependencies
None new. The collection reports come from `java.lang.management` and `com.sun.management` (module `jdk.management`, part of every JRE the project uses).

## E) Backend Needed?
No. Test code, a script and documentation; the plug-in JAR does not change.

## F) Operations
- **New dependencies → health check:** none
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none
- **docs/operations.md:** section 13 explains both memory figures, the method, the budget and the note that the full-size figures follow the run on this branch; the runbook "Performance run red or over budget" (section 10) covers the live heap mark (EC-2)

## Decision Log
- **Decision:** count a collection when the old generation shrinks | **Alternative:** only full collections, or a periodic `System.gc()` | **Trade-off:** G1 rarely runs full collections, and forced ones would change the check times; the old generation shrinking is the collector's own evidence that old objects were reclaimed (2026-12-10)
- **Decision:** heap after the collection without eden | **Alternative:** all heap areas | **Trade-off:** G1's remark pause does not collect eden, which then holds new, mostly short-lived objects; counting it would add allocation noise (2026-12-10)
- **Decision:** read `OFE_CHECK_WORKER_MAX_HEAP` from the file as text | **Alternative:** `docker compose config` | **Trade-off:** the in-process layout also runs without Compose (Docker Desktop); the line is one known key in the runner service (2026-12-10)
- **Decision:** AC-2 in a child JVM | **Alternative:** in the test JVM | **Trade-off:** the test JVM's heap size and other tests' data would blur the figure; a child costs a second (2026-12-10)
