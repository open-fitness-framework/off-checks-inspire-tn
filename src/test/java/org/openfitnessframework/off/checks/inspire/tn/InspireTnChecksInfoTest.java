package org.openfitnessframework.off.checks.inspire.tn;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class InspireTnChecksInfoTest {

  @Test
  void tracksTheSpecificationDraft() {
    assertThat(InspireTnChecksInfo.SPEC_VERSION).isEqualTo("0.3-draft");
  }
}
