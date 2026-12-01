package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.domain.LedgerFailures;
import dev.alinedbank.platform.money.Money;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.Currency;

/**
 * An amount, as in the front-end's money convention.
 *
 * @param amountMinor minor units of the currency
 * @param currency ISO 4217 alphabetic code
 */
record MoneyView(long amountMinor, @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {

  /**
   * Converts to money.
   *
   * @return the amount
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting} for a currency
   *     that does not exist
   */
  Money toMoney() {
    try {
      return Money.of(amountMinor, Currency.getInstance(currency));
    } catch (IllegalArgumentException unknown) {
      throw LedgerFailures.invalidPosting("Unknown currency " + currency);
    }
  }

  /**
   * Maps money.
   *
   * @param money the amount
   * @return its view
   */
  static MoneyView from(Money money) {
    return new MoneyView(money.amountMinor(), money.currency().getCurrencyCode());
  }
}
