package dev.alinedbank.platform.money;

import java.util.Currency;

/**
 * Thrown when two amounts in different currencies are combined. Converting between currencies is an
 * explicit operation with a rate; it never happens implicitly.
 */
public final class CurrencyMismatchException extends IllegalArgumentException {

  /** Serialization version. */
  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception for an operation between two currencies.
   *
   * @param left the currency of the amount the operation was called on
   * @param right the currency of the other amount
   */
  public CurrencyMismatchException(Currency left, Currency right) {
    super("Cannot combine " + left.getCurrencyCode() + " with " + right.getCurrencyCode());
  }
}
