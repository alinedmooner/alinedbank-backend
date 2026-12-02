package dev.alinedbank.payment.domain;

import java.util.Currency;

/** The payment rails the bank is reached through, each in its own currency. */
public enum Scheme {
  /** Single Euro Payments Area credit transfers, in euros, to IBANs. */
  SEPA("EUR"),
  /** Mexico's Sistema de Pagos Electrónicos Interbancarios, in pesos, to CLABEs. */
  SPEI("MXN");

  /** The ISO 4217 code of the scheme's currency. */
  private final String currencyCode;

  /**
   * Creates the scheme.
   *
   * @param currencyCode the ISO 4217 code of its currency
   */
  Scheme(String currencyCode) {
    this.currencyCode = currencyCode;
  }

  /**
   * Returns the scheme's currency.
   *
   * @return the only currency the scheme moves
   */
  public Currency currency() {
    return Currency.getInstance(currencyCode);
  }
}
