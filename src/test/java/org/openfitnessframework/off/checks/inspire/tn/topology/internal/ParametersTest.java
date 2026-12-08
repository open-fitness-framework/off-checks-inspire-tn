package org.openfitnessframework.off.checks.inspire.tn.topology.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** The tolerance as an OFF decimal string (AC-2, decision on issue #24). */
class ParametersTest {

  @Test
  void aDecimalStringIsReadExactly() {
    Parameters p = Parameters.read(Runs.json(Runs.parameters("0.5")));
    assertThat(p.tolerance()).isEqualByComparingTo(new BigDecimal("0.5"));
    assertThat(p.tolerance().toPlainString()).isEqualTo("0.5");
    assertThat(Parameters.read(Runs.json(Runs.parameters("2"))).tolerance().toPlainString())
        .isEqualTo("2");
    assertThat(Parameters.decimal("0.0001")).isEqualByComparingTo(new BigDecimal("0.0001"));
  }

  @Test
  void aJsonNumberOrAnotherNotationIsRefused() {
    String number = Runs.parameters("0.5").replace("\"value\": \"0.5\"", "\"value\": 1");
    assertThatThrownBy(() -> Parameters.read(Runs.json(number)))
        .isInstanceOf(IllegalArgumentException.class);
    for (String t : new String[] {"1e3", ".5", "01", "-1", " 1"}) {
      assertThatThrownBy(() -> Parameters.decimal(t)).isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> Parameters.read(Runs.json(Runs.parameters("0.0"))))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
