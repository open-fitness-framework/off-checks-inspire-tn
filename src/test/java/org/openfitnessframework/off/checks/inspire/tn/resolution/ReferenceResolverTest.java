package org.openfitnessframework.off.checks.inspire.tn.resolution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openfitnessframework.off.checks.inspire.tn.resolution.Data.EX;
import static org.openfitnessframework.off.checks.inspire.tn.resolution.Data.doc;
import static org.openfitnessframework.off.checks.inspire.tn.resolution.Data.files;

import java.nio.file.Path;
import java.util.List;
import javax.xml.namespace.QName;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openfitnessframework.off.checks.inspire.tn.resolution.ResolutionParameters.IdentifierRuleParameter;

/** AC-6 to AC-13 and EC-1 to EC-5, EC-9: the shared resolution rules. */
class ReferenceResolverTest {

  private static final QName NODE = new QName(EX, "Node");
  private static final QName LINK = new QName(EX, "Link");
  private static final QName POINT = new QName(Data.GML, "Point");

  @TempDir Path dir;

  private static final ResolutionParameters SNAPSHOT_SCOPE =
      new ResolutionParameters(FragmentScope.SNAPSHOT, List.of(), List.of());

  private static String node(String id) {
    return "<ex:Node gml:id=\"" + id + "\"/>";
  }

  private static String link(String id, String href) {
    return "<ex:Link gml:id=\"" + id + "\"><ex:start xlink:href=\"" + href + "\"/></ex:Link>";
  }

  private static Resolution only(Data.Read read, @Nullable List<QName> types) {
    List<Resolution> all = read.all(types);
    assertThat(all).hasSize(1);
    return all.get(0);
  }

  private static void assertResolution(
      Resolution r, ResolutionClass kind, @Nullable ResolutionCode code) {
    assertThat(r.kind()).isEqualTo(kind);
    assertThat(r.code()).isEqualTo(code);
  }

  @Test
  void aLocalFragmentResolvesInItsOwnFileAndReachesTheObject() {
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "#N1") + node("N1")))
            .read(dir, ResolutionParameters.DEFAULTS);
    Resolution r = only(read, List.of(NODE));
    assertResolution(r, ResolutionClass.RESOLVED, null);
    assertThat(read.object(r.target()).gmlId()).isEqualTo("N1");
    assertThat(r.fails()).isFalse();
    assertThat(read.resolver().parameters()).isEqualTo(ResolutionParameters.DEFAULTS);
  }

  @Test
  void aLocalFragmentToAnotherFileFailsWithFileScopeAndResolvesWithSnapshotScope() {
    Data.Builder split =
        files().file("a.gml", doc(link("L1", "#N1"))).file("b.gml", doc(node("N1")));
    Resolution file = only(split.read(dir.resolve("1"), ResolutionParameters.DEFAULTS), null);
    assertResolution(file, ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_NOT_FOUND);
    assertThat(file.fails()).isTrue();
    Resolution snapshot = only(split.read(dir.resolve("2"), SNAPSHOT_SCOPE), null);
    assertResolution(snapshot, ResolutionClass.RESOLVED, null);
  }

  @Test
  void withSnapshotScopeTheOwnFileComesFirst() {
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "#N1") + node("N1")))
            .file("b.gml", doc(node("N1")))
            .read(dir, SNAPSHOT_SCOPE);
    Resolution r = only(read, List.of(NODE));
    assertResolution(r, ResolutionClass.RESOLVED, null);
    assertThat(read.object(r.target()).file()).isEqualTo("a.gml");
  }

  @Test
  void withSnapshotScopeAnIdInTwoOtherFilesIsAmbiguous() {
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "#N1")))
            .file("b.gml", doc(node("N1")))
            .file("c.gml", doc(node("N1")))
            .read(dir, SNAPSHOT_SCOPE);
    assertResolution(only(read, null), ResolutionClass.UNRESOLVED, ResolutionCode.AMBIGUOUS_TARGET);
  }

  @Test
  void aFileFragmentCountsOnlyInItsFile() {
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "b.gml#N1") + link("L2", "b.gml#N2") + node("N2")))
            .file("b.gml", doc(node("N1")))
            .read(dir, SNAPSHOT_SCOPE);
    List<Resolution> all = read.all(List.of(NODE));
    assertResolution(all.get(0), ResolutionClass.RESOLVED, null);
    assertResolution(all.get(1), ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_NOT_FOUND);
  }

  @Test
  void fileFormsOutsideAndInvalidReferences() {
    Data.Read read =
        files()
            .file(
                "d/a.gml",
                doc(
                    link("L1", "missing.gml#N1")
                        + link("L2", "a.gml")
                        + link("L3", "../../x.gml#N1")
                        + link("L4", "/abs.gml#N1")
                        + link("L5", "")
                        + link("L6", "a b#c")))
            .read(dir, ResolutionParameters.DEFAULTS);
    List<Resolution> all = read.all();
    assertResolution(
        all.get(0), ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_FILE_NOT_IN_SNAPSHOT);
    assertResolution(all.get(1), ResolutionClass.UNRESOLVED, ResolutionCode.NO_FRAGMENT);
    assertResolution(all.get(2), ResolutionClass.EXTERNAL, null);
    assertResolution(all.get(3), ResolutionClass.EXTERNAL, null);
    assertResolution(all.get(4), ResolutionClass.INVALID, ResolutionCode.INVALID_REFERENCE);
    assertResolution(all.get(5), ResolutionClass.INVALID, ResolutionCode.INVALID_REFERENCE);
    assertThat(all.get(4).fails()).isTrue();
    assertThat(all.get(2).fails()).isFalse();
  }

  @Test
  void absoluteReferencesAreExternalWithoutAMatchingPrefix() {
    Data.Builder data =
        files()
            .file(
                "a.gml",
                doc(
                    link("L1", "https://data.example.org/N1")
                        + link("L2", "urn:x:y")
                        + "<ex:Node gml:id=\"N1\"><gml:identifier codeSpace=\"c\">"
                        + "https://data.example.org/N1</gml:identifier></ex:Node>"));
    List<Resolution> none = data.read(dir.resolve("1"), ResolutionParameters.DEFAULTS).all();
    assertResolution(none.get(0), ResolutionClass.EXTERNAL, null);
    assertResolution(none.get(1), ResolutionClass.EXTERNAL, null);
    ResolutionParameters prefixed =
        new ResolutionParameters(
            FragmentScope.FILE, List.of("https://data.example.org/"), List.of());
    List<Resolution> internal = data.read(dir.resolve("2"), prefixed).all(List.of(NODE));
    assertResolution(internal.get(0), ResolutionClass.RESOLVED, null);
    assertResolution(internal.get(1), ResolutionClass.EXTERNAL, null);
  }

  @Test
  void anInternalAbsoluteReferenceIsComparedExactly() {
    ResolutionParameters prefixed =
        new ResolutionParameters(FragmentScope.FILE, List.of("http"), List.of());
    Data.Read read =
        files()
            .file(
                "a.gml",
                doc(
                    link("L1", "http://data.example.org/N1")
                        + link("L2", "https://data.example.org/N1/")
                        + link("L3", "HTTPS://data.example.org/N1")
                        + link("L4", "  https://data.example.org/N1\n")
                        + "<ex:Node gml:id=\"N1\"><gml:identifier codeSpace=\"c\">"
                        + "https://data.example.org/N1</gml:identifier></ex:Node>"))
            .read(dir, prefixed);
    List<Resolution> all = read.all();
    assertResolution(all.get(0), ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_NOT_FOUND);
    assertResolution(all.get(1), ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_NOT_FOUND);
    assertResolution(all.get(2), ResolutionClass.EXTERNAL, null);
    assertResolution(all.get(3), ResolutionClass.RESOLVED, null);
  }

  @Test
  void anInternalAbsoluteReferenceFallsBackToItsFragmentInEveryFile() {
    ResolutionParameters prefixed =
        new ResolutionParameters(FragmentScope.FILE, List.of("https://d.example.org/"), List.of());
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "https://d.example.org/data.gml#N1")))
            .file("b.gml", doc(node("N1")))
            .read(dir, prefixed);
    assertResolution(only(read, List.of(NODE)), ResolutionClass.RESOLVED, null);
  }

  @Test
  void anIdentifierMatchDecidesOverTheFragment() {
    ResolutionParameters prefixed =
        new ResolutionParameters(FragmentScope.FILE, List.of("https://d.example.org/"), List.of());
    Data.Read read =
        files()
            .file(
                "a.gml",
                doc(
                    link("L1", "https://d.example.org/x#N1")
                        + node("N1")
                        + "<ex:Node gml:id=\"N2\"><gml:identifier codeSpace=\"c\">"
                        + "https://d.example.org/x#N1</gml:identifier></ex:Node>"))
            .read(dir, prefixed);
    Resolution r = only(read, List.of(NODE));
    assertResolution(r, ResolutionClass.RESOLVED, null);
    assertThat(read.object(r.target()).gmlId()).isEqualTo("N2");
  }

  @Test
  void identifierRulesFormIdentifiersAndASharedOneIsAmbiguous() {
    IdentifierRuleParameter rule =
        new IdentifierRuleParameter(
            new QName(EX, "id"),
            List.of(new QName(EX, "namespace"), new QName(EX, "localId")),
            "{namespace}/{localId}");
    ResolutionParameters parameters =
        new ResolutionParameters(
            FragmentScope.FILE, List.of("https://d.example.org/"), List.of(rule));
    String ident =
        "<ex:id><ex:I><ex:localId>N1</ex:localId>"
            + "<ex:namespace> https://d.example.org </ex:namespace></ex:I></ex:id>";
    Data.Builder data =
        files()
            .file(
                "a.gml",
                doc(
                    link("L1", "https://d.example.org/N1")
                        + "<ex:Node gml:id=\"N1\">"
                        + ident
                        + "</ex:Node>"));
    assertResolution(
        only(data.read(dir.resolve("1"), parameters), List.of(NODE)),
        ResolutionClass.RESOLVED,
        null);
    data.file("b.gml", doc("<ex:Node gml:id=\"N9\">" + ident + "</ex:Node>"));
    assertResolution(
        only(data.read(dir.resolve("2"), parameters), List.of(NODE)),
        ResolutionClass.UNRESOLVED,
        ResolutionCode.AMBIGUOUS_TARGET);
  }

  @Test
  void aTargetOfAnotherTypeIsWrongTargetTypeAndNamesTheObject() {
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "#L2") + link("L2", "#L1")))
            .read(dir, ResolutionParameters.DEFAULTS);
    Resolution r = read.all(List.of(NODE)).get(0);
    assertResolution(r, ResolutionClass.UNRESOLVED, ResolutionCode.WRONG_TARGET_TYPE);
    assertThat(read.object(r.target()).element()).isEqualTo(LINK);
    assertThat(r.element()).isEqualTo(LINK);
  }

  @Test
  void aNestedObjectAndTheReferencingObjectItselfAreTargets() {
    Data.Read read =
        files()
            .file(
                "a.gml",
                doc(
                    "<ex:Node gml:id=\"N1\"><ex:self xlink:href=\"#N1\"/>"
                        + "<ex:geometry><gml:Point gml:id=\"P1\"/></ex:geometry>"
                        + "<ex:geom xlink:href=\"#P1\"/></ex:Node>"))
            .read(dir, ResolutionParameters.DEFAULTS);
    List<Resolution> nodes = read.all(List.of(NODE));
    assertResolution(nodes.get(0), ResolutionClass.RESOLVED, null);
    assertResolution(nodes.get(1), ResolutionClass.UNRESOLVED, ResolutionCode.WRONG_TARGET_TYPE);
    List<Resolution> any = read.all();
    assertResolution(any.get(1), ResolutionClass.RESOLVED, null);
    assertResolution(read.all(List.of(POINT)).get(1), ResolutionClass.RESOLVED, null);
  }

  @Test
  void aTargetThatCouldLieInAnIncompleteFileIsNotAssessable() {
    String broken = doc(node("N1")).replace("</ex:Collection>", "<ex:Node");
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "#N9") + link("L2", "b.gml#N9") + link("L3", "#N1")))
            .file("b.gml", broken)
            .read(dir, SNAPSHOT_SCOPE);
    assertThat(read.resolver().allFilesReadCompletely()).isFalse();
    List<Resolution> all = read.all();
    assertResolution(
        all.get(0), ResolutionClass.NOT_ASSESSABLE, ResolutionCode.TARGET_NOT_ASSESSABLE);
    assertResolution(
        all.get(1), ResolutionClass.NOT_ASSESSABLE, ResolutionCode.TARGET_NOT_ASSESSABLE);
    assertThat(all.get(0).fails()).isFalse();
    assertResolution(all.get(2), ResolutionClass.RESOLVED, null);
  }

  @Test
  void aTargetNotFoundInACompleteFileStaysDefiniteWhileAnotherFileIsIncomplete() {
    String broken = doc(node("N1")).replace("</ex:Collection>", "<ex:Node");
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "#N9") + link("L2", "c.gml#N9")))
            .file("b.gml", broken)
            .file("c.gml", doc(node("N1")))
            .read(dir, ResolutionParameters.DEFAULTS);
    List<Resolution> all = read.all();
    assertResolution(all.get(0), ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_NOT_FOUND);
    assertResolution(all.get(1), ResolutionClass.UNRESOLVED, ResolutionCode.TARGET_NOT_FOUND);
  }

  @Test
  void aLocalFragmentInAnIncompleteFileIsNotAssessableWithFileScope() {
    String text = doc(link("L1", "#N9") + node("N1")).replace("</ex:Collection>", "<ex:Node");
    Data.Read read = files().file("a.gml", text).read(dir, ResolutionParameters.DEFAULTS);
    assertResolution(
        only(read, null), ResolutionClass.NOT_ASSESSABLE, ResolutionCode.TARGET_NOT_ASSESSABLE);
  }

  @Test
  void anInternalAbsoluteReferenceNotFoundIsNotAssessableWhileAFileIsIncomplete() {
    ResolutionParameters prefixed =
        new ResolutionParameters(FragmentScope.FILE, List.of("urn:x:"), List.of());
    Data.Read read =
        files()
            .file("a.gml", doc(link("L1", "urn:x:N1")))
            .file("b.gml", "not xml")
            .read(dir, prefixed);
    assertResolution(
        only(read, null), ResolutionClass.NOT_ASSESSABLE, ResolutionCode.TARGET_NOT_ASSESSABLE);
  }

  @Test
  void prefixesOfOneAnotherAreAllowed() {
    ResolutionParameters prefixed =
        new ResolutionParameters(
            FragmentScope.FILE,
            List.of("https://d.example.org/a/", "https://d.example.org/"),
            List.of());
    assertThat(prefixed.isInternal("https://d.example.org/b")).isTrue();
    assertThat(prefixed.isInternal("https://d.example.org/a/b")).isTrue();
    assertThat(prefixed.isInternal("https://e.example.org/")).isFalse();
  }

  @Test
  void theResolutionChecksItsComponents() {
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> new Resolution(ResolutionClass.RESOLVED, ResolutionCode.NO_FRAGMENT, -1, null))
        .isInstanceOf(IllegalArgumentException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> new Resolution(ResolutionClass.UNRESOLVED, null, -1, null))
        .isInstanceOf(IllegalArgumentException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> new Resolution(ResolutionClass.RESOLVED, null, 3, null))
        .isInstanceOf(IllegalArgumentException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> new Resolution(ResolutionClass.RESOLVED, null, -1, LINK))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(ReferenceResolver.trim(" \t\r\nx \n")).isEqualTo("x");
  }
}
