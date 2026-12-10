# Design: PROJ-16 Live Heap Budget in the Performance Job

**Spec:** [spec.md](spec.md)

## A) Components
```
src/test/java/.../tn/performance/
+-- LiveHeap                 NEW   the live heap measurement of the harness JVM: listens to the JVM's
|                                  own notifications after each garbage collection; the heap in use
|                                  right after a full collection is what the checks keep alive; it
|                                  requests a full collection when the heap may hold more than the
|                                  peak so far, spaced by the cost of the last one; keeps the largest
|                                  figure, the counts and pauses, and writes them to a progress file
|                                  after each full collection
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
- `<variant>-assess.json` gains `liveHeap`: peak live heap in bytes (or -1), the number of full collections and of those the measurement requested, their pauses in total, the collector names, the method, the heap limit (`maxHeapBytes`), and the reason when nothing was measured (EC-1).
- `<variant>-live-heap.json` (new progress file): the same figures, rewritten after each full collection, so a JVM that runs out of memory still leaves the peak measured until then (EC-4).
- `results.json` per variant: `liveHeap` with peak, budget bytes, worker heap and where it came from, mark (`within`, `over budget`, `not judged` below the full size, `not measured`), heap limit; `memory` keeps the container figures, now with a label and the mark `not judged` (shown only); the runner layout's `memoryBudget` is unchanged.

## C) Technical Decisions
- **Live heap after full collections.** Every collector announces each collection with the memory of each heap area before and after it. A full collection reclaims every unreachable object, so what is still in use right after it is what the checks keep alive. G1, the default collector in the 2-CPU, 2 GiB container, rarely runs one on its own, and its other collections leave an unknown share of garbage in the old generation (measured in the factory job: their figures overstated the live data by up to four times). So the measurement requests a full collection (`System.gc()`, from its own thread) when, after any other collection, the heap in use without eden is more than 10 % above the peak so far: only then can the live data exceed it.
- **Spaced by their cost.** The next request comes no sooner than 20 times the last requested collection's pause, and at least 1 s after it, so the extra pauses take at most about 5 % of the time: frequent while the live heap is small and cheap to collect, rarer at 1 GiB. The figures name how many collections were requested and their pauses in total; section 13 states the effect on the check times from the full run (AC-3).
- **No JVM option.** The harness keeps `-XX:MaxRAMPercentage=75` and the default collector.
- **The whole assessment, one figure.** The measurement starts before the engine harness loads and stops after the report is verified; two checks share the JVM, so the figure is their combined live data (EC-5).
- **Budget from deploy/compose.yml.** 80 % of the runner's `OFE_CHECK_WORKER_MAX_HEAP` as written in the file the operators deploy; read as text, since the measuring image carries no YAML library. The summary names the value and its source.
- **AC-2 in a child JVM.** The test starts a JVM with a 1.5 GiB heap (as in-process) and the default collector; its statement keeps 256 MiB alive and replaces kept objects in a fixed pseudo-random order (the replaced ones are dropped after they have aged into the old generation), beside short-lived objects, until it has allocated at least four times the kept amount and the measurement has seen a full collection. A child JVM keeps the figure free of the other tests' data, as PROJ-14's budget tests do.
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
- **Decision:** full collections, requested when the heap may exceed the peak, spaced by their cost | **Alternative:** count every collection after which the old generation shrank (no extra collections) | **Trade-off:** tried first: G1's remark and mixed collections leave garbage in partly live regions, so the figure reached up to four times the data kept alive; the extra full collections cost about 5 % at most and are named in section 13 (2026-12-10)
- **Decision:** spacing by 20 times the last pause, at least 1 s | **Alternative:** a fixed 15-second interval | **Trade-off:** on the scaled dataset a fixed interval sampled too rarely to catch the checks' short peaks; the cost-based spacing samples often while collections are cheap and keeps the overhead bounded (2026-12-10)
- **Decision:** the request test uses the heap without eden | **Alternative:** all heap areas | **Trade-off:** eden holds new, mostly short-lived objects; counting it would request a full collection after almost every young one (2026-12-10)
- **Decision:** read `OFE_CHECK_WORKER_MAX_HEAP` from the file as text | **Alternative:** `docker compose config` | **Trade-off:** the in-process layout also runs without Compose (Docker Desktop); the line is one known key in the runner service (2026-12-10)
- **Decision:** AC-2 in a child JVM | **Alternative:** in the test JVM | **Trade-off:** the test JVM's heap size and other tests' data would blur the figure; a child costs a second (2026-12-10)
