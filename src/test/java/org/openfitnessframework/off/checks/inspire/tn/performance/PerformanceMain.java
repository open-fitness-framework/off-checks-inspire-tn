package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Dataset;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.Recorded;
import org.openfitnessframework.off.checks.inspire.tn.performance.Datasets.RecordedFile;
import org.openfitnessframework.off.checks.inspire.tn.plugin.Json;

/**
 * The entry point of the PROJ-10 measuring image, called by {@code scripts/performance} (the one
 * implementation of a run, on GitHub and locally):
 *
 * <pre>
 * generate SIZE VARIANT DATA OUT [COPIES]
 *                                       free-space check (COPIES copies of the dataset, 2 with
 *                                       the runner layout: the job's downloaded copy), generation,
 *                                       digest check
 * assess   SIZE VARIANT DATA OUT JAR ARTIFACTS STATEMENTS
 *                                       one assessment of the four statements, judged, with
 *                                       the peak live heap of the JVM (PROJ-16, LiveHeap)
 * runner   SIZE VARIANT DATA OUT WORK STATEMENTS ARTIFACTS CGROUPS
 *                                       the runner layout of PROJ-15 (RunnerLayoutRun): one job
 *                                       through deploy/compose.yml, judged
 * report   OUT [COMPOSE]                summary.md and results.json; exit 1 if the run failed;
 *                                       COMPOSE is deploy/compose.yml, whose checkWorkerMaxHeap
 *                                       sets the live heap budget (PROJ-16)
 * record   WORK [SIZE...]               regenerates sizes and rewrites datasets.json (developers)
 * </pre>
 *
 * Exit codes: 0 done, 1 failed (wrong results, mismatching digests), 2 usage, 4 not enough disk.
 */
public final class PerformanceMain {

  /** Room kept free beside the dataset (evidence, report, JVM). */
  static final long DISK_MARGIN = 1L << 30;

  private PerformanceMain() {}

  /**
   * Runs one command.
   *
   * @param args the command and its arguments
   * @throws Exception on an unexpected failure (non-zero exit)
   */
  public static void main(String[] args) throws Exception {
    int code;
    if (args.length == 0) {
      code = usage();
    } else {
      code =
          switch (args[0]) {
            case "generate" -> args.length == 5 || args.length == 6 ? generate(args) : usage();
            case "assess" -> args.length == 8 ? assess(args) : usage();
            case "runner" -> args.length == 9 ? runner(args) : usage();
            case "report" -> args.length == 2 || args.length == 3 ? report(args) : usage();
            case "record" -> args.length >= 2 ? record(args) : usage();
            default -> usage();
          };
    }
    System.exit(code);
  }

  private static int usage() {
    System.err.println(
        "usage: generate SIZE VARIANT DATA OUT [COPIES] | assess SIZE VARIANT DATA OUT JAR"
            + " ARTIFACTS STATEMENTS | runner SIZE VARIANT DATA OUT WORK STATEMENTS ARTIFACTS"
            + " CGROUPS | report OUT [COMPOSE] | record WORK [SIZE...]");
    return 2;
  }

  private static int threads() {
    return Runtime.getRuntime().availableProcessors();
  }

  private static int generate(String[] args) throws IOException {
    Size size = Size.of(args[1]);
    Variant variant = Variant.of(args[2]);
    Path data = Path.of(args[3]);
    Path out = Files.createDirectories(Path.of(args[4]));
    int copies = args.length == 6 ? Integer.parseInt(args[5]) : 1;
    Datasets datasets = Datasets.load();
    Recorded recorded = datasets.get(size, variant);
    Files.createDirectories(data);
    clear(data);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("size", size.id());
    m.put("variant", variant.id());
    m.put("seed", datasets.seed());
    m.put("links", size.links());
    List<String> problems = new ArrayList<>();
    long free = Files.getFileStore(data).getUsableSpace();
    long needed = copies * recorded.bytes() + DISK_MARGIN;
    m.put("freeBytes", free);
    m.put("neededBytes", needed);
    m.put("copies", copies);
    if (free < needed) {
      problems.add(
          String.format(
              java.util.Locale.ROOT,
              "not enough free disk for the %s dataset: %.2f GiB free, %.2f GiB needed (%.2f GB"
                  + " of GML%s plus 1 GiB)",
              variant.id(),
              free / 1073741824.0,
              needed / 1073741824.0,
              recorded.bytes() / 1e9,
              copies > 1 ? ", the runner layout's downloaded copy of it" : ""));
      m.put("digestCheck", "not run");
      m.put("problems", problems);
      write(out.resolve(variant.id() + "-generate.json"), m);
      System.err.println(problems.get(0));
      return 4;
    }
    System.out.printf(
        "generating %s (%s): %,d links, seed %d%n",
        variant.id(), size.id(), size.links(), datasets.seed());
    long start = System.nanoTime();
    Dataset dataset =
        RoadDatasetGenerator.generate(data, size, datasets.seed(), variant, threads());
    double generation = (System.nanoTime() - start) / 1e9;
    start = System.nanoTime();
    List<String> digest = FileDigests.compare(data, recorded, threads());
    double digestSeconds = (System.nanoTime() - start) / 1e9;
    long bytes = 0;
    for (String f : dataset.files()) {
      bytes += Files.size(data.resolve(f));
    }
    m.put("files", dataset.files().size());
    m.put("bytes", bytes);
    m.put("objectTotal", dataset.objects().values().stream().mapToLong(Long::longValue).sum());
    m.put("objects", new LinkedHashMap<>(dataset.objects()));
    m.put("planted", plantedTree(dataset));
    m.put("generationSeconds", round(generation));
    m.put("digestSeconds", round(digestSeconds));
    if (!dataset.objects().equals(recorded.objects())
        || !dataset.planted().equals(recorded.planted())) {
      problems.add(
          "the generator's objects or planted defects differ from datasets.json: generator "
              + dataset.objects()
              + " "
              + dataset.planted()
              + ", recorded "
              + recorded.objects()
              + " "
              + recorded.planted());
    }
    problems.addAll(digest);
    m.put("digestCheck", digest.isEmpty() ? "passed" : "failed (" + digest.size() + " files)");
    m.put("problems", problems);
    write(out.resolve(variant.id() + "-generate.json"), m);
    System.out.printf(
        "generated %d files, %.2f GB in %.1f s; digest check %s in %.1f s%n",
        dataset.files().size(), bytes / 1e9, generation, m.get("digestCheck"), digestSeconds);
    for (String p : problems) {
      System.err.println(p);
    }
    return problems.isEmpty() ? 0 : 1;
  }

  private static Map<String, Object> plantedTree(Dataset dataset) {
    Map<String, Object> p = new LinkedHashMap<>();
    p.put("wrongCodes", new java.util.TreeMap<>(dataset.planted().wrongCodes()));
    p.put("danglingStartNodes", dataset.planted().danglingStartNodes());
    p.put("danglingEndNodes", dataset.planted().danglingEndNodes());
    p.put("movedEnds", dataset.planted().movedEnds());
    p.put("schemaErrors", dataset.planted().schemaErrors());
    return p;
  }

  private static int assess(String[] args) throws IOException {
    Size size = Size.of(args[1]);
    Variant variant = Variant.of(args[2]);
    Path data = Path.of(args[3]);
    Path out = Files.createDirectories(Path.of(args[4]));
    Path jar = Path.of(args[5]);
    Path artifacts = Path.of(args[6]);
    StatementsFile statements = StatementsFile.load(Path.of(args[7]), artifacts);
    Recorded recorded = Datasets.load().get(size, variant);
    System.out.printf(
        "assessing %s (%s) with %d CPUs and a %.2f GiB heap%n",
        variant.id(), size.id(), threads(), Runtime.getRuntime().maxMemory() / 1073741824.0);
    AssessmentRun.Result result;
    MemorySampler sampler = MemorySampler.start(out.resolve(variant.id() + "-memory.json"));
    LiveHeap live = LiveHeap.start(out.resolve(variant.id() + "-live-heap.json"));
    try {
      result = AssessmentRun.run(jar, data, artifacts, statements, recorded);
    } finally {
      live.close();
      sampler.stop();
    }
    Map<String, Object> memory = sampler.figures();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("size", size.id());
    m.put("variant", variant.id());
    Map<String, Object> jvm = new LinkedHashMap<>();
    jvm.put("cpus", threads());
    jvm.put("maxHeapBytes", Runtime.getRuntime().maxMemory());
    jvm.put("version", System.getProperty("java.version"));
    m.put("jvm", jvm);
    m.putAll(result.tree());
    m.put("memory", memory);
    m.put("liveHeap", live.figures());
    write(out.resolve(variant.id() + "-assess.json"), m);
    System.out.printf(
        "assessment of %s: %s in %.1f s%n",
        variant.id(),
        result.passed() ? "as expected" : "NOT as expected",
        result.wallMillis() / 1000.0);
    for (AssessmentRun.CheckFigures c : result.checks()) {
      System.out.printf(
          "  %-24s %8.1f s  %-12s %s%n",
          c.title(), c.durationMillis() / 1000.0, c.budget(), c.result());
    }
    System.out.printf(
        "  peak live heap %s (%d full collections, %d requested by the measurement, %.1f s of"
            + " pauses)%n",
        live.peak() < 0 ? "not measured" : Report.gib(live.peak()),
        live.fullCollections(),
        live.requestedCollections(),
        live.requestedPauseMillis() / 1000.0);
    for (String p : result.problems()) {
      System.err.println("  " + p);
    }
    return result.passed() ? 0 : 1;
  }

  private static int report(String[] args) throws IOException {
    Path compose = args.length == 3 ? Path.of(args[2]) : null;
    return Report.write(Path.of(args[1]), WorkerHeap.read(compose)) ? 0 : 1;
  }

  private static int runner(String[] args) throws IOException, InterruptedException {
    Size size = Size.of(args[1]);
    Variant variant = Variant.of(args[2]);
    Path out = Files.createDirectories(Path.of(args[4]));
    Path artifacts = Path.of(args[7]);
    StatementsFile statements = StatementsFile.load(Path.of(args[6]), artifacts);
    Recorded recorded = Datasets.load().get(size, variant);
    boolean passed =
        RunnerLayoutRun.run(
            recorded, Path.of(args[3]), out, Path.of(args[5]), statements, Path.of(args[8]));
    return passed ? 0 : 1;
  }

  /** Regenerates the given sizes (default: all) and rewrites the recorded datasets. */
  private static int record(String[] args) throws IOException {
    Path work = Files.createDirectories(Path.of(args[1]));
    List<Size> sizes = new ArrayList<>();
    for (int i = 2; i < args.length; i++) {
      sizes.add(Size.of(args[i]));
    }
    if (sizes.isEmpty()) {
      sizes.addAll(List.of(Size.values()));
    }
    List<Recorded> records = new ArrayList<>();
    for (Size size : Size.values()) {
      for (Variant variant : Variant.values()) {
        if (!sizes.contains(size)) {
          records.add(Datasets.load().get(size, variant));
          continue;
        }
        Path dir = work.resolve(size.id() + "-" + variant.id());
        Files.createDirectories(dir);
        clear(dir);
        Dataset d =
            RoadDatasetGenerator.generate(dir, size, RoadDatasetGenerator.SEED, variant, threads());
        Map<String, String> digests = FileDigests.sha256(dir, d.files(), threads());
        List<RecordedFile> files = new ArrayList<>();
        for (String f : d.files()) {
          files.add(
              new RecordedFile(
                  f, Files.size(dir.resolve(f)), java.util.Objects.requireNonNull(digests.get(f))));
        }
        records.add(
            new Recorded(
                size, variant, RoadDatasetGenerator.SEED, files, d.objects(), d.planted()));
        clear(dir);
        Files.delete(dir);
        System.out.printf("recorded %s/%s: %d files%n", size.id(), variant.id(), files.size());
      }
    }
    write(Datasets.SOURCE, Datasets.tree(RoadDatasetGenerator.SEED, records));
    return 0;
  }

  static void clear(Path dir) throws IOException {
    try (Stream<Path> paths = Files.walk(dir)) {
      for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
        if (!p.equals(dir)) {
          Files.delete(p);
        }
      }
    }
  }

  private static double round(double seconds) {
    return Math.round(seconds * 1000) / 1000.0;
  }

  private static void write(Path file, Map<String, Object> tree) throws IOException {
    Files.writeString(file, Json.write(tree), StandardCharsets.UTF_8);
  }
}
