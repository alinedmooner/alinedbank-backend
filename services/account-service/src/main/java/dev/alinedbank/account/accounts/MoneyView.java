package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.money.Money;

/**
 * An amount, as in the front-end's money convention.
 *
 * @param amountMinor minor units of the currency
 * @param currency ISO 4217 alphabetic code
 */
record MoneyView(long amountMinor, String currency) {

  /**
   * Maps money.
   *
   * @param money the amount
   * @return its view
   */
  static MoneyView of(Money money) {
    return new MoneyView(money.amountMinor(), money.currency().getCurrencyCode());
  }
}
