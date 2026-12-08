package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * The result of the first reading pass over a snapshot: file outcomes, reading problems, counts and
 * the lean index of objects (PROJ-14). Objects, references and void properties are not stored; the
 * second pass ({@link GmlReader#stream}) hands them on while it reads.
 *
 * <p>The index holds 128-bit hashes ({@link Hash128}) of the exact UTF-8 bytes of every valid
 * {@code gml:id} and of every identifier value, each with the number and element name of the first
 * object that has it and whether there are several. An id that occurs in more than one file gets a
 * further key per (file, id). Everything is identical for the same snapshot and rules.
 */
public final class GmlSnapshot {

  /** How many reading problems are kept per code, at least; counts stay exact. */
  public static final int KEPT_PER_CODE = 10_000;

  private static final Comparator<ReadingProblem> PROBLEM_ORDER =
      Comparator.comparing(ReadingProblem::file, Xml::compareCodePoints)
          .thenComparingInt(ReadingProblem::line)
          .thenComparingInt(ReadingProblem::column)
          .thenComparing(ReadingProblem::code);

  /** The low bits of an info word: the element name's number. */
  private static final int NAME = (1 << 30) - 1;

  /** Info flag: more than one object (in the first file, for ids). */
  private static final int SEVERAL = 1 << 31;

  /** Info flag of an id: it also occurs in another file than the first. */
  private static final int OTHER_FILES = 1 << 30;

  private final SnapshotFiles snapshotFiles;
  private final List<IdentifierRule> rules;

  private final List<String> paths = new ArrayList<>();
  private final Map<String, Integer> fileNumbers = new HashMap<>();
  private final List<FileOutcome> outcomes = new ArrayList<>();
  private final IntArray objectStart = new IntArray();
  private final List<BitSet> fileNames = new ArrayList<>();

  private final Map<ProblemCode, Long> problemCounts = new EnumMap<>(ProblemCode.class);
  private final List<ReadingProblem> problems = new ArrayList<>();

  private final Interner<QName> names = new Interner<>();
  private final Hash128 hash = new Hash128();
  private final KeyTable ids = new KeyTable();
  private final KeyTable fileIds = new KeyTable();
  private final KeyTable values = new KeyTable();
  private int objects;
  private int idsInSeveralFiles;
  private int identifiersHeldBySeveral;
  private long objectsWithIdentifiers;

  private int file = -1;
  private String path = "";
  private IntArray fileLine = new IntArray();
  private IntArray fileColumn = new IntArray();

  private final long[] ruleMatches;
  private final long[] ruleIncomplete;

  GmlSnapshot(SnapshotFiles snapshotFiles, List<IdentifierRule> rules) {
    this.snapshotFiles = snapshotFiles;
    this.rules = List.copyOf(rules);
    this.ruleMatches = new long[rules.size()];
    this.ruleIncomplete = new long[rules.size()];
  }

  // ---------------------------------------------------------------- building (first pass)

  int startFile(String filePath) {
    paths.add(filePath);
    fileNumbers.putIfAbsent(filePath, paths.size() - 1);
    outcomes.add(FileOutcome.NOT_READ);
    objectStart.add(objects);
    fileNames.add(new BitSet());
    file = paths.size() - 1;
    path = filePath;
    fileLine = new IntArray();
    fileColumn = new IntArray();
    return file;
  }

  void endFile(int fileIndex, FileOutcome outcome) {
    outcomes.set(fileIndex, outcome);
    fileLine = new IntArray();
    fileColumn = new IntArray();
  }

  /** The collector of the first reading pass. */
  Collector collector() {
    return collector;
  }

  private final Collector collector = new Index();

  /** Builds the lean index from what the parser finds. */
  private final class Index implements Collector {

    @Override
    public void problem(ReadingProblem problem) {
      long before = problemCounts.getOrDefault(problem.code(), 0L);
      problemCounts.put(problem.code(), before + 1);
      if (before < KEPT_PER_CODE) {
        problems.add(problem);
      }
    }

    @Override
    public void object(
        int object,
        int line,
        int column,
        QName element,
        String gmlId,
        boolean validId,
        boolean member,
        int enclosing,
        @Nullable String enclosingId) {
      objects = object + 1;
      fileLine.add(line);
      fileColumn.add(column);
      int name = names.number(element);
      fileNames.get(file).set(name);
      if (!validId) {
        return;
      }
      hash.hash(gmlId);
      long h = hash.high();
      long l = hash.low();
      if (!ids.probe(h, l)) {
        ids.insert(h, l, object, name);
        return;
      }
      int e = ids.entry();
      int first = ids.object(e);
      int info = ids.info(e);
      if (fileOf(first) == file) {
        ids.info(e, info | SEVERAL);
        duplicate(line, column, gmlId, first);
        return;
      }
      if ((info & OTHER_FILES) == 0) {
        ids.info(e, info | OTHER_FILES);
        idsInSeveralFiles++;
      }
      long fh = inFileHigh(h, file);
      long fl = inFileLow(l, file);
      if (!fileIds.probe(fh, fl)) {
        fileIds.insert(fh, fl, object, name);
        return;
      }
      int f = fileIds.entry();
      fileIds.info(f, fileIds.info(f) | SEVERAL);
      duplicate(line, column, gmlId, fileIds.object(f));
    }

    private void duplicate(int line, int column, String gmlId, int first) {
      int at = first - objectStart.get(file);
      problem(
          new ReadingProblem(
              ProblemCode.DUPLICATE_GML_ID,
              path,
              line,
              column,
              null,
              gmlId,
              fileLine.get(at),
              fileColumn.get(at)));
    }

    @Override
    public void identifier(
        int object,
        QName element,
        @Nullable String codeSpace,
        String value,
        int rule,
        boolean firstOfObject) {
      if (firstOfObject) {
        objectsWithIdentifiers++;
      }
      hash.hash(value);
      long h = hash.high();
      long l = hash.low();
      if (!values.probe(h, l)) {
        values.insert(h, l, object, names.number(element));
        return;
      }
      int e = values.entry();
      int info = values.info(e);
      if ((info & SEVERAL) == 0 && values.object(e) != object) {
        values.info(e, info | SEVERAL);
        identifiersHeldBySeveral++;
      }
    }

    @Override
    public void rule(int rule, boolean matched) {
      if (matched) {
        ruleMatches[rule]++;
      } else {
        ruleIncomplete[rule]++;
      }
    }

    @Override
    public void reference(
        int line,
        int column,
        QName element,
        int enclosing,
        @Nullable String enclosingId,
        @Nullable QName outer,
        String value,
        boolean mayBeVoid) {
      // not stored: the second pass hands references on
    }

    @Override
    public void voidProperty(
        int line,
        int column,
        QName element,
        int enclosing,
        @Nullable String enclosingId,
        @Nullable QName outer,
        @Nullable String nilReason,
        boolean xsiNil) {
      // not stored: the second pass hands void properties on
    }
  }

  GmlSnapshot seal() {
    problems.sort(PROBLEM_ORDER);
    fileLine = new IntArray();
    fileColumn = new IntArray();
    return this;
  }

  /** The key of an id in one file: the id's key, mixed with the file number. */
  private static long inFileHigh(long h, int file) {
    return h ^ Hash128.mix(0x9e3779b97f4a7c15L * (file + 1L));
  }

  private static long inFileLow(long l, int file) {
    return l ^ Hash128.mix(~(0xbf58476d1ce4e5b9L * (file + 1L)));
  }

  /** The file of an object, given where each file's objects start. */
  private int fileOf(int object) {
    int low = 0;
    int high = objectStart.size() - 1;
    while (low < high) {
      int mid = (low + high + 1) >>> 1;
      if (objectStart.get(mid) <= object) {
        low = mid;
      } else {
        high = mid - 1;
      }
    }
    return low;
  }

  private ObjectMatch match(KeyTable table, int entry, boolean several) {
    if (several) {
      return ObjectMatch.SEVERAL;
    }
    return new ObjectMatch(
        1, table.object(entry), Objects.requireNonNull(names.value(table.info(entry) & NAME)));
  }

  // ---------------------------------------------------------------- public API

  /**
   * The files that were read and how.
   *
   * @return the files
   */
  public SnapshotFiles snapshotFiles() {
    return snapshotFiles;
  }

  /**
   * One result per listed file, in reading order.
   *
   * @return the file results
   */
  public List<FileResult> files() {
    List<FileResult> files = new ArrayList<>();
    for (int i = 0; i < paths.size(); i++) {
      files.add(new FileResult(paths.get(i), outcomes.get(i)));
    }
    return List.copyOf(files);
  }

  /**
   * The result of one file.
   *
   * @param filePath the snapshot-relative path
   * @return the result, or empty if the path is not listed
   */
  public Optional<FileResult> file(String filePath) {
    Integer i = fileNumbers.get(filePath);
    return i == null ? Optional.empty() : Optional.of(new FileResult(filePath, outcomes.get(i)));
  }

  /**
   * The number of a file in reading order.
   *
   * @param filePath the snapshot-relative path
   * @return the index into {@link #files()}, or -1 if the path is not listed
   */
  public int fileNumber(String filePath) {
    Integer i = fileNumbers.get(filePath);
    return i == null ? -1 : i;
  }

  /**
   * The kept reading problems (at least the first {@link #KEPT_PER_CODE} per code), ordered by file
   * path (code points), line, column and code; problems without location come first in a file.
   *
   * @return the problems
   */
  public List<ReadingProblem> problems() {
    return List.copyOf(problems);
  }

  /**
   * The exact number of reading problems with a code, kept or not.
   *
   * @param code the code
   * @return the count
   */
  public long problemCount(ProblemCode code) {
    return problemCounts.getOrDefault(code, 0L);
  }

  /**
   * How many objects were read, in all files.
   *
   * @return the count
   */
  public int objectCount() {
    return objects;
  }

  /**
   * The objects with a valid {@code gml:id} in one file.
   *
   * @param fileIndex the file's number in reading order
   * @param gmlId the id as written
   * @return what was found
   */
  public ObjectMatch byId(int fileIndex, String gmlId) {
    hash.hash(gmlId);
    long h = hash.high();
    long l = hash.low();
    if (!ids.probe(h, l)) {
      return ObjectMatch.NONE;
    }
    int e = ids.entry();
    int info = ids.info(e);
    if (fileOf(ids.object(e)) == fileIndex) {
      return match(ids, e, (info & SEVERAL) != 0);
    }
    if ((info & OTHER_FILES) == 0
        || !fileIds.probe(inFileHigh(h, fileIndex), inFileLow(l, fileIndex))) {
      return ObjectMatch.NONE;
    }
    int f = fileIds.entry();
    return match(fileIds, f, (fileIds.info(f) & SEVERAL) != 0);
  }

  /**
   * The objects with a valid {@code gml:id} in any file.
   *
   * @param gmlId the id as written
   * @return what was found
   */
  public ObjectMatch byId(String gmlId) {
    hash.hash(gmlId);
    if (!ids.probe(hash.high(), hash.low())) {
      return ObjectMatch.NONE;
    }
    int e = ids.entry();
    return match(ids, e, (ids.info(e) & (SEVERAL | OTHER_FILES)) != 0);
  }

  /**
   * The objects that carry an identifier value, from {@code gml:identifier} (any or no code space)
   * or a composite rule. Values compare exactly.
   *
   * @param value the value, trimmed
   * @return what was found
   */
  public ObjectMatch byIdentifier(String value) {
    hash.hash(value);
    if (!values.probe(hash.high(), hash.low())) {
      return ObjectMatch.NONE;
    }
    int e = values.entry();
    return match(values, e, (values.info(e) & SEVERAL) != 0);
  }

  /**
   * How many distinct {@code gml:id}s occur in more than one file (not a reading problem).
   *
   * @return the count
   */
  public int idsInSeveralFiles() {
    return idsInSeveralFiles;
  }

  /**
   * How many distinct identifier values are held by more than one object.
   *
   * @return the count
   */
  public int identifiersHeldBySeveralObjects() {
    return identifiersHeldBySeveral;
  }

  /**
   * How many objects have at least one identifier.
   *
   * @return the count
   */
  public long objectsWithIdentifiers() {
    return objectsWithIdentifiers;
  }

  /**
   * The composite identifier rules of this pass.
   *
   * @return the rules
   */
  public List<IdentifierRule> rules() {
    return rules;
  }

  /**
   * How many objects got an identifier from a rule.
   *
   * @param rule the index of the rule in {@link #rules()}
   * @return the count
   */
  public long ruleMatches(int rule) {
    return ruleMatches[rule];
  }

  /**
   * How many objects have the rule's property but lack a child the template needs.
   *
   * @param rule the index of the rule in {@link #rules()}
   * @return the count
   */
  public long ruleIncomplete(int rule) {
    return ruleIncomplete[rule];
  }

  /**
   * The number of the first object of a file; the file's objects are numbered consecutively in
   * document order up to {@link #objectEnd(int)}.
   *
   * @param fileIndex the file's number in reading order (the index into {@link #files()})
   * @return the number of its first object
   */
  public int firstObject(int fileIndex) {
    return objectStart.get(fileIndex);
  }

  /**
   * The number after the last object of a file.
   *
   * @param fileIndex the file's number in reading order
   * @return the exclusive end of its objects
   */
  public int objectEnd(int fileIndex) {
    return fileIndex + 1 < objectStart.size() ? objectStart.get(fileIndex + 1) : objects;
  }

  /**
   * Whether a file holds an object with one of these element names.
   *
   * @param fileIndex the file's number in reading order
   * @param elements the element names
   * @return {@code true} if it does
   */
  public boolean holds(int fileIndex, Collection<QName> elements) {
    BitSet held = fileNames.get(fileIndex);
    for (QName element : elements) {
      int n = names.find(element);
      if (n >= 0 && held.get(n)) {
        return true;
      }
    }
    return false;
  }

  /**
   * A reference of a file, classified as PROJ-4 does.
   *
   * @param fileIndex the file's number in reading order
   * @param line the 1-based line of the element's start tag
   * @param column its 1-based column
   * @param element the element that carries the {@code xlink:href}
   * @param enclosing the nearest object among the element and its ancestors, or -1
   * @param enclosingId that object's {@code gml:id}, or {@code null}
   * @param value the value exactly as written
   * @return the reference
   */
  public Reference reference(
      int fileIndex,
      int line,
      int column,
      QName element,
      int enclosing,
      @Nullable String enclosingId,
      String value) {
    String filePath = paths.get(fileIndex);
    UriReferences.Classification c = UriReferences.classify(value, filePath);
    String resolved = c.resolvedPath();
    return new Reference(
        filePath,
        line,
        column,
        element,
        enclosing,
        enclosingId,
        value,
        c.form(),
        resolved,
        resolved != null && snapshotFiles.isListed(resolved),
        c.fragment(),
        outcomes.get(fileIndex) == FileOutcome.INCOMPLETE);
  }
}
