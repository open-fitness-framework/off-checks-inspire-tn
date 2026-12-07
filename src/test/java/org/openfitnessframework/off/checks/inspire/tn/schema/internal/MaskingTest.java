package org.openfitnessframework.off.checks.inspire.tn.schema.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** AC-16, AC-17, EC-9: messages are masked by the JDK's own English templates. */
class MaskingTest {

  /** The English message bundle of the running JDK's XML Schema implementation. */
  private static Properties jdkMessages() throws Exception {
    FileSystem jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
    Path file =
        jrt.getPath(
            "/modules/java.xml/com/sun/org/apache/xerces/internal/impl/msg/"
                + "XMLSchemaMessages.properties");
    Properties p = new Properties();
    try (InputStream in = Files.newInputStream(file)) {
      p.load(in);
    }
    return p;
  }

  /** A template's text with its placeholders as the JDK's message format would render them. */
  private static String placeholders(String pattern) {
    Object[] args = {"{0}", "{1}", "{2}", "{3}"};
    try {
      return new MessageFormat(pattern, Locale.ROOT).format(args);
    } catch (IllegalArgumentException e) {
      return pattern; // not a message format pattern (no arguments)
    }
  }

  @Test
  void everyTemplateIsExactlyAMessageOfTheRunningJdk() throws Exception {
    Properties jdk = jdkMessages();
    Set<String> rendered = new HashSet<>();
    for (String key : jdk.stringPropertyNames()) {
      rendered.add(placeholders(jdk.getProperty(key)));
    }
    for (Masking.Template t : Masking.TEMPLATES) {
      String full = t.constraint() + ": " + t.text();
      assertThat(rendered).as("template %s", t.constraint()).contains(full);
    }
  }

  @Test
  void everyValidationMessageOfTheRunningJdkHasATemplate() throws Exception {
    Properties jdk = jdkMessages();
    Set<String> templates = new HashSet<>();
    for (Masking.Template t : Masking.TEMPLATES) {
      templates.add(t.constraint() + ": " + t.text());
    }
    List<String> missing = new ArrayList<>();
    for (String key : jdk.stringPropertyNames()) {
      String text = placeholders(jdk.getProperty(key));
      if (text.startsWith("cvc-") && !templates.contains(text)) {
        missing.add(key);
      }
    }
    assertThat(missing).isEmpty();
  }

  @Test
  void dataValuesAreMaskedAndNamesAndSchemaValuesKept() {
    Masking.Masked m =
        Masking.mask(
            "cvc-pattern-valid: Value 'SECRET-1' is not facet-valid with respect to pattern"
                + " '[A-Z]{3}' for type 'Code'.",
            List.of("SECRET-1"));
    assertThat(m.constraint()).isEqualTo("cvc-pattern-valid");
    assertThat(m.message())
        .isEqualTo(
            "cvc-pattern-valid: Value '{value}' is not facet-valid with respect to pattern"
                + " '[A-Z]{3}' for type 'Code'.");

    Masking.Masked attribute =
        Masking.mask(
            "cvc-attribute.3: The value 'SECRET-2' of attribute 'size' on element 't:part' is not"
                + " valid with respect to its type, 'positiveInteger'.",
            List.of());
    assertThat(attribute.message())
        .isEqualTo(
            "cvc-attribute.3: The value '{value}' of attribute 'size' on element 't:part' is not"
                + " valid with respect to its type, 'positiveInteger'.");
  }

  @Test
  void aMessageWithoutDataValueIsKeptUnchanged() {
    String message =
        "cvc-complex-type.2.4.b: The content of element 't:Feature' is not complete. One of"
            + " '{\"http://example.org/t\":required}' is expected.";
    assertThat(Masking.mask(message, List.of()).message()).isEqualTo(message);
  }

  @Test
  void aValueThatImitatesTheTemplateCannotMoveDataIntoAKeptArgument() {
    String data = "x' is not facet-valid with respect to enumeration '[LEAK]";
    String message =
        "cvc-enumeration-valid: Value '"
            + data
            + "' is not facet-valid with respect to enumeration '[alpha, beta]'. It must be a value"
            + " from the enumeration.";
    Masking.Masked m = Masking.mask(message, List.of(data));
    assertThat(m.message()).doesNotContain("LEAK").contains("'[alpha, beta]'");

    // without the value to prove the split, every argument is masked
    Masking.Masked unproven = Masking.mask(message, List.of("other"));
    assertThat(unproven.message())
        .isEqualTo(
            "cvc-enumeration-valid: Value '{value}' is not facet-valid with respect to enumeration"
                + " '{value}'. It must be a value from the enumeration.");
  }

  @Test
  void aNameArgumentNeverSwallowsAQuotedValue() {
    String message = "cvc-type.3.1.3: The value 'a' of element 'b' of element 't:x' is not valid.";
    assertThat(Masking.mask(message, List.of()).message())
        .isEqualTo("cvc-type.3.1.3: The value '{value}' of element 't:x' is not valid.");
  }

  @Test
  void theValueCheckAcceptsCollapsedValuesAndTokens() {
    assertThat(Masking.isValueOf("a b", List.of(" a\n\tb "))).isTrue();
    assertThat(Masking.isValueOf("b", List.of("a  b c"))).isTrue();
    assertThat(Masking.isValueOf("b c", List.of("a b c x"))).isFalse();
    assertThat(Masking.isValueOf("", List.of("a b"))).isFalse();
    assertThat(Masking.isValueOf("", List.of(""))).isTrue();
    assertThat(Masking.isValueOf("z", List.of("a b"))).isFalse();
  }

  @Test
  void anUnknownMessageIsReplacedEntirely() {
    Masking.Masked m = Masking.mask("Something 'SECRET' happened.", List.of());
    assertThat(m.constraint()).isEqualTo(Masking.UNKNOWN);
    assertThat(m.message()).isEqualTo(Masking.VALUE);
    assertThat(Masking.mask("cvc-unknown.9: 'SECRET'", List.of()).message())
        .isEqualTo(Masking.VALUE);
  }

  @Test
  void identityConstraintAndPrefixMessagesAreRecognised() {
    assertThat(
            Masking.mask(
                    "cvc-identity-constraint.4.1: Duplicate unique value [SECRET] declared for"
                        + " identity constraint \"u\" of element \"t:Collection\".",
                    List.of())
                .message())
        .isEqualTo(
            "cvc-identity-constraint.4.1: Duplicate unique value [{value}] declared for identity"
                + " constraint \"u\" of element \"t:Collection\".");
    assertThat(
            Masking.mask(
                    "UndeclaredPrefix: Cannot resolve 'q:SECRET' as a QName: the prefix 'q' is not"
                        + " declared.",
                    List.of())
                .message())
        .isEqualTo(
            "UndeclaredPrefix: Cannot resolve '{value}' as a QName: the prefix '{value}' is not"
                + " declared.");
  }

  @Test
  void everyTemplateMasksEveryDataArgument() {
    for (Masking.Template t : Masking.TEMPLATES) {
      String message = t.constraint() + ": " + t.text();
      List<String> values = new ArrayList<>();
      for (int i = 0; i < t.args().size(); i++) {
        String sample = t.args().get(i) == Masking.Arg.DATA ? "DATA" + i : "kept" + i;
        message = message.replace("{" + i + "}", sample);
        if (t.args().get(i) == Masking.Arg.DATA) {
          values.add(sample);
        }
      }
      Masking.Masked m = Masking.mask(message, values);
      assertThat(m.constraint()).as(t.text()).isEqualTo(t.constraint());
      assertThat(m.message()).as(t.text()).doesNotContain("DATA");
      for (int i = 0; i < t.args().size(); i++) {
        if (t.args().get(i) != Masking.Arg.DATA) {
          assertThat(m.message()).as(t.text()).contains("kept" + i);
        }
      }
    }
  }
}
