package dev.alinedbank.platform.testsupport.fixtures.violations.domain;

import org.springframework.stereotype.Component;

/** Domain fixture that breaks the rules: a Spring annotation and a floating-point field. */
@Component
public class Rate {

  /** Interest rate as a double. */
  private double value;

  /**
   * Returns the rate.
   *
   * @return the rate
   */
  public double value() {
    return value;
  }
}
