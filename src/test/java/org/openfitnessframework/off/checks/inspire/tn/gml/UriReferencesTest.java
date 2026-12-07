package org.openfitnessframework.off.checks.inspire.tn.gml;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UriReferencesTest {

  @ParameterizedTest(name = "{0} from {1} -> {2}")
  @CsvSource(
      delimiter = '|',
      nullValues = "NULL",
      value = {
        // AC-19 table
        "#RoadNode_17|roads.gml|LOCAL_FRAGMENT|NULL|RoadNode_17",
        "nodes.gml#RoadNode_17|roads.gml|FILE_FRAGMENT|nodes.gml|RoadNode_17",
        "nodes.gml|roads.gml|FILE|nodes.gml|NULL",
        "nodes.gml#|roads.gml|FILE|nodes.gml|NULL",
        "../other.gml#a|roads.gml|OUTSIDE_SNAPSHOT|NULL|NULL",
        "https://data.example.org/tn.gml#RoadNode_17|roads.gml|ABSOLUTE_FRAGMENT|NULL|RoadNode_17",
        "http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway|roads.gml"
            + "|ABSOLUTE|NULL|NULL",
        "urn:x-example:node:17|roads.gml|ABSOLUTE|NULL|NULL",
        "http://a/b#|roads.gml|ABSOLUTE|NULL|NULL",
        // resolution against the referencing file's directory
        "nodes.gml#n|sub/roads.gml|FILE_FRAGMENT|sub/nodes.gml|n",
        "../nodes.gml#n|sub/roads.gml|FILE_FRAGMENT|nodes.gml|n",
        "./a/../b.gml|sub/roads.gml|FILE|sub/b.gml|NULL",
        "../../x.gml|sub/roads.gml|OUTSIDE_SNAPSHOT|NULL|NULL",
        "/abs/x.gml#a|roads.gml|OUTSIDE_SNAPSHOT|NULL|NULL",
        "//host/x.gml|roads.gml|OUTSIDE_SNAPSHOT|NULL|NULL",
        "sub/|roads.gml|FILE|sub/|NULL",
        ".|sub/roads.gml|FILE|sub/|NULL",
        "..|sub/roads.gml|FILE|./|NULL",
        "a//b.gml|roads.gml|FILE|a/b.gml|NULL",
        "my%20file.gml#x%20y|roads.gml|FILE_FRAGMENT|my file.gml|x%20y",
        "bad%FF.gml|roads.gml|FILE|bad%FF.gml|NULL",
        "?q=1#f|roads.gml|FILE_FRAGMENT|roads.gml|f",
        "nodes.gml?q=1|roads.gml|FILE|nodes.gml|NULL",
        "roads.gml#x|roads.gml|FILE_FRAGMENT|roads.gml|x",
        // EC-9: whitespace around the value
        "' \t#n1 \n'|roads.gml|LOCAL_FRAGMENT|NULL|n1",
        // authorities
        "http://user:pw@host:8080/p?q#f|r.gml|ABSOLUTE_FRAGMENT|NULL|f",
        "http://[::1]/p|r.gml|ABSOLUTE|NULL|NULL",
        "http://[2001:db8::7]:80/p|r.gml|ABSOLUTE|NULL|NULL",
        "http://[1:2:3:4:5:6:7:8]/|r.gml|ABSOLUTE|NULL|NULL",
        "http://[::ffff:192.0.2.1]/|r.gml|ABSOLUTE|NULL|NULL",
        "http://[1:2:3:4:5:6:192.0.2.1]/|r.gml|ABSOLUTE|NULL|NULL",
        "http://[v1.fe80::a+en1]/|r.gml|ABSOLUTE|NULL|NULL",
        "http://host:/p|r.gml|ABSOLUTE|NULL|NULL",
        "mailto:a@b.c|r.gml|ABSOLUTE|NULL|NULL",
        "x+y.z-w:rest|r.gml|ABSOLUTE|NULL|NULL",
      })
  void classifies(String value, String from, ReferenceForm form, String path, String fragment) {
    UriReferences.Classification c = UriReferences.classify(value, from);
    assertThat(c.form()).isEqualTo(form);
    assertThat(c.resolvedPath()).isEqualTo(path);
    assertThat(c.fragment()).isEqualTo(fragment);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        "#",
        " # ",
        "http://a b",
        "a b.gml",
        "#a#b",
        "x.gml#a b",
        "x.gml?a b",
        "100%",
        "%zz",
        "%4",
        "a:b:c with space",
        "1abc:foo",
        "c:\\path\\file.gml",
        "http://[::1/p",
        "http://[zz::1]/",
        "http://[1::2::3]/",
        "http://[1:2:3:4:5:6:7]/",
        "http://[1:2:3:4:5:6:7:8:9]/",
        "http://[12345::]/",
        "http://[1.2.3.4::]/",
        "http://[::1.2.3]/",
        "http://[::1.2.3.256]/",
        "http://[::1.2.3.04]/",
        "http://[::1.2.3.]/",
        "http://[::1.2.3.1234]/",
        "http://[::1.2.3.x]/",
        "http://[v.x]/",
        "http://[vz.x]/",
        "http://[v1.]/",
        "http://[v1.x y]/",
        "http://[::1]x/",
        "http://host:8a/",
        "http://ho st/",
        "http://us er@host/",
        "http://%zz/",
        "http://us%zzer@h/",
        "a/b:c d",
        "é.gml",
        "x.gml#%",
        "x.gml?%g0",
      })
  void refusesWhatIsNoUriReference(String value) {
    assertThat(UriReferences.classify(value, "r.gml").form()).isEqualTo(ReferenceForm.INVALID);
  }

  @ParameterizedTest
  @ValueSource(strings = {"a:b", "./a:b", "a/b:c", "http://[::]/", "http://h/%41"})
  void acceptsUriReferences(String value) {
    assertThat(UriReferences.isUriReference(value)).isTrue();
  }
}
