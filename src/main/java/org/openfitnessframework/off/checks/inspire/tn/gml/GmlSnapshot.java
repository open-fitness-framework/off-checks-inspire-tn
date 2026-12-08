package org.openfitnessframework.off.checks.inspire.tn.gml;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * The result of one reading pass over a snapshot: file outcomes, reading problems, the object index
 * by {@code gml:id} and identifier, references and void properties. Everything is in file order
 * (the order of {@link SnapshotFiles#paths()}) and document order, and identical for the same
 * snapshot and rules.
 *
 * <p>Objects, references and void properties are stored in compact columns; the records returned
 * are created on access.
 */
public final class GmlSnapshot {

  /** How many reading problems are kept per code, at least; counts stay exact. */
  public static final int KEPT_PER_CODE = 10_000;

  private static final Comparator<ReadingProblem> PROBLEM_ORDER =
      Comparator.comparing(ReadingProblem::file, Xml::compareCodePoints)
          .thenComparingInt(ReadingProblem::line)
          .thenComparingInt(ReadingProblem::column)
          .thenComparing(ReadingProblem::code);

  private final SnapshotFiles snapshotFiles;
  private final List<IdentifierRule> rules;

  private final List<String> paths = new ArrayList<>();
  private final List<FileOutcome> outcomes = new ArrayList<>();
  private final IntArray objectStart = new IntArray();
  private final IntArray referenceStart = new IntArray();
  private final IntArray voidStart = new IntArray();

  private final Map<ProblemCode, Long> problemCounts = new EnumMap<>(ProblemCode.class);
  private final List<ReadingProblem> problems = new ArrayList<>();

  private final Interner<QName> names = new Interner<>();
  private final Interner<String> smallValues = new Interner<>();

  private final IntArray objectLine = new IntArray();
  private final IntArray objectColumn = new IntArray();
  private final IntArray objectName = new IntArray();
  private final IntArray objectEnclosing = new IntArray();
  private final StringStore objectIds = new StringStore();
  private final BitSet objectMember = new BitSet();
  private final BitSet objectInvalid = new BitSet();
  private final KeyIndex ids = new KeyIndex(objectIds);
  private final IntArray idLastFile = new IntArray();
  private final IntArray idFirstInLastFile = new IntArray();
  private final BitSet idInSeveralFiles = new BitSet();
  private int idsInSeveralFiles;

  private final IntArray identifierObject = new IntArray();
  private final IntArray identifierRule = new IntArray();
  private final IntArray identifierCodeSpace = new IntArray();
  private final StringStore identifierValue = new StringStore();
  private final KeyIndex values = new KeyIndex(identifierValue);
  private final IntArray valueFirstObject = new IntArray();
  private final BitSet valueHeldBySeveral = new BitSet();
  private int identifiersHeldBySeveral;

  private final IntArray referenceLine = new IntArray();
  private final IntArray referenceColumn = new IntArray();
  private final IntArray referenceName = new IntArray();
  private final IntArray referenceEnclosing = new IntArray();
  private final StringStore referenceValue = new StringStore();

  private final IntArray voidLine = new IntArray();
  private final IntArray voidColumn = new IntArray();
  private final IntArray voidName = new IntArray();
  private final IntArray voidEnclosing = new IntArray();
  private final IntArray voidReason = new IntArray();
  private final BitSet voidXsiNil = new BitSet();

  private final long[] ruleMatches;
  private final long[] ruleIncomplete;

  GmlSnapshot(SnapshotFiles snapshotFiles, List<IdentifierRule> rules) {
    this.snapshotFiles = snapshotFiles;
    this.rules = List.copyOf(rules);
    this.ruleMatches = new long[rules.size()];
    this.ruleIncomplete = new long[rules.size()];
  }

  // ---------------------------------------------------------------- building (package-private)

  int startFile(String path) {
    paths.add(path);
    outcomes.add(FileOutcome.NOT_READ);
    objectStart.add(objectIds.size());
    referenceStart.add(referenceValue.size());
    voidStart.add(voidReason.size());
    return paths.size() - 1;
  }

  void endFile(int file, FileOutcome outcome) {
    outcomes.set(file, outcome);
  }

  void addProblem(ReadingProblem problem) {
    long before = problemCounts.getOrDefault(problem.code(), 0L);
    problemCounts.put(problem.code(), before + 1);
    if (before < KEPT_PER_CODE) {
      problems.add(problem);
    }
  }

  int name(QName name) {
    return names.number(name);
  }

  /**
   * Adds an object of the file started last.
   *
   * @return the index of the first object with the same valid id in the same file, or -1
   */
  int addObject(
      int file, int line, int column, int name, String id, boolean member, int enclosing) {
    int index = objectIds.add(id);
    objectLine.add(line);
    objectColumn.add(column);
    objectName.add(name);
    objectEnclosing.add(enclosing);
    if (member) {
      objectMember.set(index);
    }
    if (!Xml.isNcName(id)) {
      objectInvalid.set(index);
      return -1;
    }
    int distinct = ids.add(id, index);
    if (distinct == idLastFile.size()) {
      idLastFile.add(file);
      idFirstInLastFile.add(index);
      return -1;
    }
    if (idLastFile.get(distinct) == file) {
      return idFirstInLastFile.get(distinct);
    }
    if (!idInSeveralFiles.get(distinct)) {
      idInSeveralFiles.set(distinct);
      idsInSeveralFiles++;
    }
    idLastFile.set(distinct, file);
    idFirstInLastFile.set(distinct, index);
    return -1;
  }

  int objectCount() {
    return objectIds.size();
  }

  int objectLine(int index) {
    return objectLine.get(index);
  }

  int objectColumn(int index) {
    return objectColumn.get(index);
  }

  void addIdentifier(int object, @Nullable String codeSpace, String value, int rule) {
    int entry = identifierValue.add(value);
    identifierObject.add(object);
    identifierRule.add(rule);
    identifierCodeSpace.add(smallValues.number(codeSpace));
    int distinct = values.add(value, entry);
    if (distinct == valueFirstObject.size()) {
      valueFirstObject.add(object);
    } else if (!valueHeldBySeveral.get(distinct) && valueFirstObject.get(distinct) != object) {
      valueHeldBySeveral.set(distinct);
      identifiersHeldBySeveral++;
    }
  }

  void countRule(int rule, boolean matched) {
    if (matched) {
      ruleMatches[rule]++;
    } else {
      ruleIncomplete[rule]++;
    }
  }

  /** Adds a reference of the file started last. */
  void addReference(int line, int column, int name, int enclosing, String value) {
    referenceLine.add(line);
    referenceColumn.add(column);
    referenceName.add(name);
    referenceEnclosing.add(enclosing);
    referenceValue.add(value);
  }

  /** Adds a void property of the file started last. */
  void addVoid(
      int line, int column, int name, int enclosing, @Nullable String nilReason, boolean xsiNil) {
    int index = voidReason.size();
    voidLine.add(line);
    voidColumn.add(column);
    voidName.add(name);
    voidEnclosing.add(enclosing);
    voidReason.add(smallValues.number(nilReason));
    if (xsiNil) {
      voidXsiNil.set(index);
    }
  }

  GmlSnapshot seal() {
    problems.sort(PROBLEM_ORDER);
    return this;
  }

  /** The file of an entry, given where each file's entries start. */
  private static int fileOf(IntArray starts, int index) {
    int low = 0;
    int high = starts.size() - 1;
    while (low < high) {
      int mid = (low + high + 1) >>> 1;
      if (starts.get(mid) <= index) {
        low = mid;
      } else {
        high = mid - 1;
      }
    }
    return low;
  }

  private QName nameOf(int number) {
    return Objects.requireNonNull(names.value(number));
  }

  private @Nullable String idOf(int object) {
    return object < 0 ? null : objectIds.get(object);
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
   * @param path the snapshot-relative path
   * @return the result, or empty if the path is not listed
   */
  public Optional<FileResult> file(String path) {
    int i = paths.indexOf(path);
    return i < 0 ? Optional.empty() : Optional.of(new FileResult(path, outcomes.get(i)));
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
   * All objects in file and document order.
   *
   * @return the objects
   */
  public List<GmlObject> objects() {
    return new AbstractList<>() {
      @Override
      public GmlObject get(int index) {
        return object(index);
      }

      @Override
      public int size() {
        return objectIds.size();
      }
    };
  }

  /**
   * One object.
   *
   * @param index its index
   * @return the object
   */
  public GmlObject object(int index) {
    Objects.checkIndex(index, objectIds.size());
    int enclosing = objectEnclosing.get(index);
    int file = fileOf(objectStart, index);
    return new GmlObject(
        index,
        paths.get(file),
        objectLine.get(index),
        objectColumn.get(index),
        nameOf(objectName.get(index)),
        objectIds.get(index),
        !objectInvalid.get(index),
        objectMember.get(index),
        enclosing,
        idOf(enclosing),
        outcomes.get(file) == FileOutcome.INCOMPLETE);
  }

  /**
   * Every object with a {@code gml:id} in any file, in file and document order.
   *
   * @param gmlId the id
   * @return the objects
   */
  public List<GmlObject> objectsById(String gmlId) {
    List<GmlObject> found = new ArrayList<>();
    int distinct = ids.find(gmlId);
    if (distinct >= 0) {
      for (int i = ids.first(distinct); i >= 0; i = ids.next(i)) {
        found.add(object(i));
      }
    }
    return found;
  }

  /**
   * Every object with a {@code gml:id} in one file, in document order.
   *
   * @param file the snapshot-relative path of the file
   * @param gmlId the id
   * @return the objects
   */
  public List<GmlObject> objectsById(String file, String gmlId) {
    List<GmlObject> found = new ArrayList<>();
    for (GmlObject object : objectsById(gmlId)) {
      if (object.file().equals(file)) {
        found.add(object);
      }
    }
    return found;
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
   * All identifiers: from {@code gml:identifier} and from the composite rules, in the order they
   * were found.
   *
   * @return the identifiers
   */
  public List<Identifier> identifiers() {
    return new AbstractList<>() {
      @Override
      public Identifier get(int index) {
        return identifier(index);
      }

      @Override
      public int size() {
        return identifierValue.size();
      }
    };
  }

  private Identifier identifier(int entry) {
    return new Identifier(
        identifierObject.get(entry),
        smallValues.value(identifierCodeSpace.get(entry)),
        identifierValue.get(entry),
        identifierRule.get(entry));
  }

  /**
   * Every object that carries an identifier value, from {@code gml:identifier} (any or no code
   * space) or a composite rule, in file and document order. Values compare exactly.
   *
   * @param value the value, trimmed
   * @return the objects
   */
  public List<GmlObject> objectsByIdentifier(String value) {
    return objectsWithIdentifier(value, false, null);
  }

  /**
   * Every object whose {@code gml:identifier} has this code space and value, in file and document
   * order.
   *
   * @param codeSpace the code space, or {@code null} for none
   * @param value the value, trimmed
   * @return the objects
   */
  public List<GmlObject> objectsByIdentifier(@Nullable String codeSpace, String value) {
    return objectsWithIdentifier(value, true, codeSpace);
  }

  private List<GmlObject> objectsWithIdentifier(
      String value, boolean byCodeSpace, @Nullable String codeSpace) {
    int distinct = values.find(value);
    if (distinct < 0) {
      return List.of();
    }
    IntArray found = new IntArray();
    for (int e = values.first(distinct); e >= 0; e = values.next(e)) {
      if (!byCodeSpace
          || (identifierRule.get(e) < 0
              && Objects.equals(codeSpace, smallValues.value(identifierCodeSpace.get(e))))) {
        found.add(identifierObject.get(e));
      }
    }
    int[] sorted = new int[found.size()];
    for (int i = 0; i < sorted.length; i++) {
      sorted[i] = found.get(i);
    }
    Arrays.sort(sorted);
    List<GmlObject> objects = new ArrayList<>();
    for (int i = 0; i < sorted.length; i++) {
      if (i == 0 || sorted[i] != sorted[i - 1]) {
        objects.add(object(sorted[i]));
      }
    }
    return objects;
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
   * The index of the first object of a file; the file's objects are numbered consecutively in
   * document order up to {@link #objectEnd(int)}.
   *
   * @param file the file's number in reading order (the index into {@link #files()})
   * @return the index of its first object
   */
  public int firstObject(int file) {
    return objectStart.get(file);
  }

  /**
   * The index after the last object of a file.
   *
   * @param file the file's number in reading order
   * @return the exclusive end of its objects
   */
  public int objectEnd(int file) {
    return file + 1 < objectStart.size() ? objectStart.get(file + 1) : objectIds.size();
  }

  /**
   * The element name of an object, without creating the object's record.
   *
   * @param index the object's index
   * @return its namespace and local name
   */
  public QName objectElement(int index) {
    Objects.checkIndex(index, objectIds.size());
    return nameOf(objectName.get(index));
  }

  /**
   * The reference carried by the element whose start tag is at a position of a file.
   *
   * @param file the file's number in reading order
   * @param line the 1-based line of the element's start tag
   * @param column the 1-based column of the element's start tag
   * @return the index into {@link #references()}, or -1 if no reference starts there
   */
  public int referenceAt(int file, int line, int column) {
    int low = referenceStart.get(file);
    int high =
        (file + 1 < referenceStart.size() ? referenceStart.get(file + 1) : referenceValue.size())
            - 1;
    while (low <= high) {
      int mid = (low + high) >>> 1;
      int l = referenceLine.get(mid);
      int c = referenceColumn.get(mid);
      int cmp = l != line ? Integer.compare(l, line) : Integer.compare(c, column);
      if (cmp == 0) {
        return mid;
      }
      if (cmp < 0) {
        low = mid + 1;
      } else {
        high = mid - 1;
      }
    }
    return -1;
  }

  /**
   * All references in file and document order.
   *
   * @return the references
   */
  public List<Reference> references() {
    return new AbstractList<>() {
      @Override
      public Reference get(int index) {
        return reference(index);
      }

      @Override
      public int size() {
        return referenceValue.size();
      }
    };
  }

  private Reference reference(int index) {
    int file = fileOf(referenceStart, index);
    String path = paths.get(file);
    String value = referenceValue.get(index);
    UriReferences.Classification c = UriReferences.classify(value, path);
    int enclosing = referenceEnclosing.get(index);
    String resolved = c.resolvedPath();
    return new Reference(
        path,
        referenceLine.get(index),
        referenceColumn.get(index),
        nameOf(referenceName.get(index)),
        enclosing,
        idOf(enclosing),
        value,
        c.form(),
        resolved,
        resolved != null && snapshotFiles.isListed(resolved),
        c.fragment(),
        outcomes.get(file) == FileOutcome.INCOMPLETE);
  }

  /**
   * All void properties in file and document order.
   *
   * @return the void properties
   */
  public List<VoidProperty> voidProperties() {
    return new AbstractList<>() {
      @Override
      public VoidProperty get(int index) {
        return voidProperty(index);
      }

      @Override
      public int size() {
        return voidReason.size();
      }
    };
  }

  private VoidProperty voidProperty(int index) {
    int file = fileOf(voidStart, index);
    int enclosing = voidEnclosing.get(index);
    return new VoidProperty(
        paths.get(file),
        voidLine.get(index),
        voidColumn.get(index),
        nameOf(voidName.get(index)),
        enclosing,
        idOf(enclosing),
        smallValues.value(voidReason.get(index)),
        voidXsiNil.get(index),
        outcomes.get(file) == FileOutcome.INCOMPLETE);
  }
}
