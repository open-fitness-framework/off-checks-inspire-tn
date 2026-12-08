package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;

/**
 * Both reading passes over a small test snapshot (PROJ-14): the first pass's {@link GmlSnapshot},
 * and everything the second pass hands on, collected into lists so that the tests can look at
 * objects, identifiers, references and void properties as PROJ-4 defines them. The lookups by id
 * and identifier are computed from these records and checked against the lean index each time.
 */
final class Streamed {

  private final GmlSnapshot snapshot;
  private final List<GmlObject> objects = new ArrayList<>();
  private final List<Identifier> identifiers = new ArrayList<>();
  private final List<Reference> references = new ArrayList<>();
  private final List<VoidProperty> voids = new ArrayList<>();

  private Streamed(GmlSnapshot snapshot) {
    this.snapshot = snapshot;
  }

  /** Reads the files with both passes. */
  static Streamed read(GmlReader reader, SnapshotFiles files) throws InterruptedException {
    GmlSnapshot snapshot = reader.read(files);
    Streamed s = new Streamed(snapshot);
    for (int f = 0; f < snapshot.files().size(); f++) {
      reader.stream(
          snapshot,
          f,
          new GmlReader.Sink() {
            @Override
            public void object(GmlObject object) {
              s.objects.add(object);
            }

            @Override
            public void identifier(Identifier identifier) {
              s.identifiers.add(identifier);
            }

            @Override
            public void reference(Reference reference, @Nullable QName outer, boolean onVoid) {
              s.references.add(reference);
            }

            @Override
            public void voidProperty(VoidProperty property, @Nullable QName outer) {
              s.voids.add(property);
            }
          });
    }
    return s;
  }

  GmlSnapshot snapshot() {
    return snapshot;
  }

  List<FileResult> files() {
    return snapshot.files();
  }

  Optional<FileResult> file(String path) {
    return snapshot.file(path);
  }

  SnapshotFiles snapshotFiles() {
    return snapshot.snapshotFiles();
  }

  List<ReadingProblem> problems() {
    return snapshot.problems();
  }

  long problemCount(ProblemCode code) {
    return snapshot.problemCount(code);
  }

  int idsInSeveralFiles() {
    return snapshot.idsInSeveralFiles();
  }

  int identifiersHeldBySeveralObjects() {
    return snapshot.identifiersHeldBySeveralObjects();
  }

  List<IdentifierRule> rules() {
    return snapshot.rules();
  }

  long ruleMatches(int rule) {
    return snapshot.ruleMatches(rule);
  }

  long ruleIncomplete(int rule) {
    return snapshot.ruleIncomplete(rule);
  }

  List<GmlObject> objects() {
    return List.copyOf(objects);
  }

  GmlObject object(int index) {
    for (GmlObject o : objects) {
      if (o.index() == index) {
        return o;
      }
    }
    throw new IndexOutOfBoundsException(index);
  }

  List<Identifier> identifiers() {
    return List.copyOf(identifiers);
  }

  List<Reference> references() {
    return List.copyOf(references);
  }

  List<VoidProperty> voidProperties() {
    return List.copyOf(voids);
  }

  /** The objects with a valid id in any file; the lean index must agree. */
  List<GmlObject> objectsById(String gmlId) {
    List<GmlObject> found =
        objects.stream().filter(o -> o.validId() && o.gmlId().equals(gmlId)).toList();
    agrees(snapshot.byId(gmlId), found);
    return found;
  }

  /** The objects with a valid id in one file; the lean index must agree. */
  List<GmlObject> objectsById(String file, String gmlId) {
    List<GmlObject> found = objectsById(gmlId).stream().filter(o -> o.file().equals(file)).toList();
    int number = snapshot.fileNumber(file);
    if (number >= 0) {
      agrees(snapshot.byId(number, gmlId), found);
    }
    return found;
  }

  /** The objects carrying an identifier value; the lean index must agree. */
  List<GmlObject> objectsByIdentifier(String value) {
    List<GmlObject> found = withIdentifier(value, false, null);
    agrees(snapshot.byIdentifier(value), found);
    return found;
  }

  /** The objects whose {@code gml:identifier} has this code space and value (records only). */
  List<GmlObject> objectsByIdentifier(@Nullable String codeSpace, String value) {
    return withIdentifier(value, true, codeSpace);
  }

  private List<GmlObject> withIdentifier(
      String value, boolean byCodeSpace, @Nullable String codeSpace) {
    TreeSet<Integer> numbers = new TreeSet<>();
    for (Identifier i : identifiers) {
      if (i.value().equals(value)
          && (!byCodeSpace || (i.isGmlIdentifier() && Objects.equals(codeSpace, i.codeSpace())))) {
        numbers.add(i.objectIndex());
      }
    }
    return numbers.stream().map(this::object).toList();
  }

  private static void agrees(ObjectMatch match, List<GmlObject> found) {
    assertThat(match.count()).as("lean index count").isEqualTo(Math.min(2, found.size()));
    if (found.size() == 1) {
      assertThat(match.object()).isEqualTo(found.get(0).index());
      assertThat(match.element()).isEqualTo(found.get(0).element());
    }
  }
}
