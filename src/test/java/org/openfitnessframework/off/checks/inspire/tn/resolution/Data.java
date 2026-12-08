package org.openfitnessframework.off.checks.inspire.tn.resolution;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlObject;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlReader;
import org.openfitnessframework.off.checks.inspire.tn.gml.GmlSnapshot;
import org.openfitnessframework.off.checks.inspire.tn.gml.Reference;
import org.openfitnessframework.off.checks.inspire.tn.gml.SnapshotFiles;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;

/** Small GML snapshots written at test time for the resolution tests. */
final class Data {

  static final String GML = "http://www.opengis.net/gml/3.2";
  static final String EX = "https://example.org/ns";

  private Data() {}

  /** A document in namespace {@code ex} around the given content. */
  static String doc(String content) {
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        + "<ex:Collection xmlns:ex=\""
        + EX
        + "\" xmlns:gml=\""
        + GML
        + "\" xmlns:xlink=\"http://www.w3.org/1999/xlink\""
        + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n"
        + content
        + "\n</ex:Collection>\n";
  }

  static JsonObject json(String text) {
    Validation<JsonValue> v = OffJson.parse(text.getBytes(StandardCharsets.UTF_8));
    if (!v.isValid() || !(v.value() instanceof JsonObject o)) {
      throw new IllegalArgumentException("not a JSON object");
    }
    return o;
  }

  /** Files of one snapshot, in the order added. */
  static final class Builder {
    final Map<String, String> files = new LinkedHashMap<>();

    Builder file(String name, String content) {
      files.put(name, content);
      return this;
    }

    Read read(Path dir, ResolutionParameters parameters) {
      try {
        for (Map.Entry<String, String> e : files.entrySet()) {
          Path f = dir.resolve(e.getKey());
          Files.createDirectories(Objects.requireNonNull(f.getParent()));
          Files.writeString(f, e.getValue(), StandardCharsets.UTF_8);
        }
        GmlReader reader = parameters.reader();
        GmlSnapshot snapshot = reader.read(SnapshotFiles.of(dir, new ArrayList<>(files.keySet())));
        List<Reference> references = new ArrayList<>();
        List<GmlObject> objects = new ArrayList<>();
        for (int f = 0; f < snapshot.files().size(); f++) {
          reader.stream(
              snapshot,
              f,
              new GmlReader.Sink() {
                @Override
                public void object(GmlObject object) {
                  objects.add(object);
                }

                @Override
                public void reference(
                    Reference reference,
                    javax.xml.namespace.@Nullable QName outer,
                    boolean onVoidProperty) {
                  references.add(reference);
                }
              });
        }
        return new Read(snapshot, new ReferenceResolver(snapshot, parameters), references, objects);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
    }
  }

  static Builder files() {
    return new Builder();
  }

  /** A read snapshot with its resolver, and the references and objects of the second pass. */
  record Read(
      GmlSnapshot snapshot,
      ReferenceResolver resolver,
      List<Reference> references,
      List<GmlObject> objects) {

    /** The object with a number. */
    GmlObject object(int index) {
      return objects.stream().filter(o -> o.index() == index).findFirst().orElseThrow();
    }

    /** The resolutions of all references, in order. */
    List<Resolution> all(@Nullable List<javax.xml.namespace.QName> targetTypes) {
      List<Resolution> out = new ArrayList<>();
      references.forEach(r -> out.add(resolver.resolve(r, targetTypes)));
      return out;
    }

    List<Resolution> all() {
      return all(null);
    }
  }
}
