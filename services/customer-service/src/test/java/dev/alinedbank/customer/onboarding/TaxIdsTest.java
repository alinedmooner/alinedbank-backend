package dev.alinedbank.customer.onboarding;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Tax identifiers per market: a Spanish DNI or NIE with its control letter, and a Mexican CURP with
 * its shape and check digit.
 */
class TaxIdsTest {

  @Test
  void aDniOrNieNeedsItsControlLetter() {
    assertThat(TaxIds.isValid("ES", "12345678Z")).isTrue();
    assertThat(TaxIds.isValid("ES", "12345678A")).isFalse();
    assertThat(TaxIds.isValid("ES", "X1234567L")).isTrue();
    assertThat(TaxIds.isValid("ES", "Y1234567X")).isTrue();
    assertThat(TaxIds.isValid("ES", "X1234567A")).isFalse();
    assertThat(TaxIds.isValid("ES", "1234567Z")).isFalse();
  }

  @Test
  void aCurpNeedsItsShapeAndCheckDigit() {
    assertThat(TaxIds.isValid("MX", "HEGG560427MVZRRL04")).isTrue();
    assertThat(TaxIds.isValid("MX", "HEGG560427MVZRRL05")).isFalse();
    assertThat(TaxIds.isValid("MX", "HEGG560427XVZRRL04")).isFalse();
    assertThat(TaxIds.isValid("MX", "12345678Z")).isFalse();
  }

  @Test
  void otherMarketsHaveNoValidTaxIds() {
    assertThat(TaxIds.isValid("FR", "12345678Z")).isFalse();
  }
}
