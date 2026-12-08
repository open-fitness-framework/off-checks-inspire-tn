package org.openfitnessframework.off.checks.inspire.tn.performance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Planted;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Size;
import org.openfitnessframework.off.checks.inspire.tn.gml.RoadDatasetGenerator.Variant;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;

/**
 * The recorded design-target datasets (PROJ-10 AC-7, AC-8): {@code
 * src/test/resources/performance/datasets.json} holds the seed and, per size and variant, every
 * file with its SHA-256 and size, the objects per feature type and the planted defects. The
 * expected counts of every check follow from them ({@link Expectations}). The file changes only
 * together with the generator ({@code PerformanceMain record}).
 */
final class Datasets {

  /** The class-path resource of the recorded datasets. */
  static final String RESOURCE = "/performance/datasets.json";

  /** The file in the source tree, for {@code PerformanceMain record}. */
  static final Path SOURCE = Path.of("src", "test", "resources", "performance", "datasets.json");

  private final long seed;
  private final Map<String, Recorded> datasets;

  private Datasets(long seed, Map<String, Recorded> datasets) {
    this.seed = seed;
    this.datasets = datasets;
  }

  /**
   * One recorded file.
   *
   * @param name the snapshot-relative name
   * @param bytes its size
   * @param sha256 its SHA-256, lower-case hex
   */
  record RecordedFile(String name, long bytes, String sha256) {}

  /**
   * One recorded dataset.
   *
   * @param size the size
   * @param variant the variant
   * @param seed the seed
   * @param files the files, sorted by name
   * @param objects objects per element name
   * @param planted the planted defects
   */
  record Recorded(
      Size size,
      Variant variant,
      long seed,
      List<RecordedFile> files,
      Map<String, Long> objects,
      Planted planted) {

    /** Copies the collections. */
    Recorded {
      files = List.copyOf(files);
      objects = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(objects));
    }

    long bytes() {
      return files.stream().mapToLong(RecordedFile::bytes).sum();
    }

    long objectTotal() {
      return objects.values().stream().mapToLong(Long::longValue).sum();
    }

    List<String> names() {
      return files.stream().map(RecordedFile::name).toList();
    }
  }

  /**
   * The recorded datasets from the class path.
   *
   * @return the datasets
   * @throws IOException if the resource is missing or unreadable
   */
  static Datasets load() throws IOException {
    try (InputStream in = Datasets.class.getResourceAsStream(RESOURCE)) {
      if (in == null) {
        throw new IOException("class-path resource " + RESOURCE + " is missing");
      }
      return parse(JsonTree.parse(in.readAllBytes(), RESOURCE));
    }
  }

  static Datasets parse(JsonObject root) {
    long seed = JsonTree.number(root, "/seed");
    Map<String, Recorded> datasets = new LinkedHashMap<>();
    for (Size size : Size.values()) {
      for (Variant variant : Variant.values()) {
        String base = "/sizes/" + size.id() + "/variants/" + variant.id();
        if (JsonTree.at(root, base).isEmpty()) {
          continue;
        }
        if (JsonTree.number(root, "/sizes/" + size.id() + "/links") != size.links()
            || JsonTree.number(root, "/sizes/" + size.id() + "/regions") != size.regions()) {
          throw new IllegalArgumentException(
              "datasets.json: size " + size.id() + " does not match the generator");
        }
        List<RecordedFile> files = new ArrayList<>();
        for (JsonValue f : JsonTree.array(root, base + "/files")) {
          files.add(
              new RecordedFile(
                  JsonTree.string(f, "/name"),
                  JsonTree.number(f, "/bytes"),
                  JsonTree.string(f, "/sha256")));
        }
        Map<String, Long> objects = new LinkedHashMap<>();
        JsonTree.object(root, base + "/objects")
            .members()
            .forEach((k, v) -> objects.put(k, JsonTree.number(v, "")));
        Map<String, Long> wrong = new LinkedHashMap<>();
        JsonTree.object(root, base + "/planted/wrongCodes")
            .members()
            .forEach((k, v) -> wrong.put(k, JsonTree.number(v, "")));
        Planted planted =
            new Planted(
                wrong,
                JsonTree.number(root, base + "/planted/danglingStartNodes"),
                JsonTree.number(root, base + "/planted/danglingEndNodes"),
                JsonTree.number(root, base + "/planted/movedEnds"),
                JsonTree.number(root, base + "/planted/schemaErrors"));
        datasets.put(
            key(size, variant), new Recorded(size, variant, seed, files, objects, planted));
      }
    }
    return new Datasets(seed, datasets);
  }

  private static String key(Size size, Variant variant) {
    return size.id() + "/" + variant.id();
  }

  long seed() {
    return seed;
  }

  /**
   * The recorded dataset of a size and variant.
   *
   * @param size the size
   * @param variant the variant
   * @return the record
   * @throws IllegalArgumentException if it is not recorded
   */
  Recorded get(Size size, Variant variant) {
    Recorded r = datasets.get(key(size, variant));
    if (r == null) {
      throw new IllegalArgumentException(
          "no recorded digests for size " + size.id() + ", variant " + variant.id());
    }
    return r;
  }

  /**
   * The JSON tree of a set of records, as written by {@code PerformanceMain record}.
   *
   * @param seed the seed
   * @param records the records
   * @return the tree
   */
  static Map<String, Object> tree(long seed, List<Recorded> records) {
    Map<String, Object> root = new LinkedHashMap<>();
    root.put(
        "description",
        "Recorded PROJ-10 datasets of RoadDatasetGenerator's design-target layout: per size and"
            + " variant the SHA-256 and size of every file, the objects per feature type and the"
            + " planted defects. Written by PerformanceMain record; changes only together with the"
            + " generator, in the same pull request.");
    root.put("seed", seed);
    Map<String, Object> sizes = new LinkedHashMap<>();
    for (Recorded r : records) {
      @SuppressWarnings("unchecked")
      Map<String, Object> size =
          (Map<String, Object>)
              sizes.computeIfAbsent(
                  r.size().id(),
                  k -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("links", r.size().links());
                    m.put("regions", r.size().regions());
                    m.put("variants", new LinkedHashMap<String, Object>());
                    return m;
                  });
      @SuppressWarnings("unchecked")
      Map<String, Object> variants =
          (Map<String, Object>) java.util.Objects.requireNonNull(size.get("variants"));
      Map<String, Object> v = new LinkedHashMap<>();
      v.put("bytes", r.bytes());
      List<Object> files = new ArrayList<>();
      for (RecordedFile f : r.files()) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("name", f.name());
        file.put("bytes", f.bytes());
        file.put("sha256", f.sha256());
        files.add(file);
      }
      v.put("files", files);
      v.put("objects", new LinkedHashMap<>(r.objects()));
      Map<String, Object> planted = new LinkedHashMap<>();
      planted.put("wrongCodes", new java.util.TreeMap<>(r.planted().wrongCodes()));
      planted.put("danglingStartNodes", r.planted().danglingStartNodes());
      planted.put("danglingEndNodes", r.planted().danglingEndNodes());
      planted.put("movedEnds", r.planted().movedEnds());
      planted.put("schemaErrors", r.planted().schemaErrors());
      v.put("planted", planted);
      variants.put(r.variant().id(), v);
    }
    root.put("sizes", sizes);
    return root;
  }
}
