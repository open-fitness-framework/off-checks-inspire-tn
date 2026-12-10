package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** PROJ-16 AC-4, EC-3: the worker heap the live heap budget follows. */
class WorkerHeapTest {

  /** AC-4: the example deploys a 1 GiB worker heap, so the budget is 0.8 GiB. */
  @Test
  void theExampleSetsOneGibibyteAndTheBudgetIsEightyPercent() throws Exception {
    WorkerHeap heap = WorkerHeap.read(Path.of("deploy", "compose.yml"));
    assertThat(heap.bytes()).isEqualTo(1L << 30);
    assertThat(heap.source()).isEqualTo("OFE_CHECK_WORKER_MAX_HEAP of deploy/compose.yml");
    assertThat(heap.budget()).isEqualTo((1L << 30) * 8 / 10);
  }

  /** EC-3: another value in the runner service moves the budget with it; other services do not. */
  @Test
  void theBudgetFollowsTheRunnerServicesValue() {
    List<String> lines =
        List.of(
            "services:",
            "  ofe:",
            "    environment:",
            "      OFE_CHECK_WORKER_MAX_HEAP: \"4g\"",
            "  runner:",
            "    image: x",
            "    # OFE_CHECK_WORKER_MAX_HEAP: \"8g\"",
            "    environment:",
            "      OFE_CHECK_PARALLELISM: \"2\"",
            "      OFE_CHECK_WORKER_MAX_HEAP: \"2147483648\"  # two",
            "volumes:",
            "  jobs: {}");
    WorkerHeap heap = WorkerHeap.parse(lines);
    assertThat(heap.bytes()).isEqualTo(2L << 30);
    assertThat(heap.budget()).isEqualTo((2L << 30) * 8 / 10);
    assertThat(
            WorkerHeap.parse(
                    List.of(
                        "services:",
                        "  runner:",
                        "    environment:",
                        "      - OFE_CHECK_WORKER_MAX_HEAP=1536m"))
                .bytes())
        .isEqualTo(1536L << 20);
  }

  /** AC-4: without a value in the runner service, off-engine's default 1 GiB. */
  @Test
  void withoutAValueOffEnginesDefaultApplies(@TempDir Path dir) throws Exception {
    WorkerHeap none =
        WorkerHeap.parse(
            List.of(
                "services:",
                "  runner:",
                "    environment:",
                "      OFE_CHECK_PARALLELISM: \"2\"",
                "  ofe:",
                "    environment:",
                "      OFE_CHECK_WORKER_MAX_HEAP: \"4g\""));
    assertThat(none.bytes()).isEqualTo(WorkerHeap.OFE_DEFAULT);
    assertThat(none.source()).contains("default").contains("sets no");
    WorkerHeap missing = WorkerHeap.read(dir.resolve("compose.yml"));
    assertThat(missing.bytes()).isEqualTo(WorkerHeap.OFE_DEFAULT);
    assertThat(missing.source()).contains("not available");
    assertThat(WorkerHeap.read(null).bytes()).isEqualTo(WorkerHeap.OFE_DEFAULT);
    Files.writeString(dir.resolve("compose.yml"), "services: {}\n");
    assertThat(WorkerHeap.read(dir.resolve("compose.yml")).tree())
        .containsEntry("budgetPercent", 80)
        .containsEntry("workerMaxHeapBytes", WorkerHeap.OFE_DEFAULT);
  }
}
