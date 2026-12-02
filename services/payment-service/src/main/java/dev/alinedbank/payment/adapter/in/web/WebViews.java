package dev.alinedbank.payment.adapter.in.web;

import dev.alinedbank.platform.money.AccountIdentifier;
import dev.alinedbank.platform.money.Money;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Shapes shared by the customer's endpoints, as the front-end's contract names them. */
final class WebViews {

  /** Not instantiable. */
  private WebViews() {}

  /**
   * The front-end's {@code AccountIdentifier}.
   *
   * @param kind {@code IBAN} or {@code CLABE}
   * @param value the number, in wire format in answers
   */
  record IdentifierView(
      @NotBlank @Pattern(regexp = "IBAN|CLABE") String kind, @NotBlank String value) {

    /**
     * Converts a number.
     *
     * @param identifier the number
     * @return its view
     */
    static IdentifierView of(AccountIdentifier identifier) {
      return new IdentifierView(identifier.kind().name(), identifier.value());
    }
  }

  /**
   * The front-end's {@code Money}.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record MoneyView(long amountMinor, @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {

    /**
     * Converts an amount.
     *
     * @param money the amount
     * @return its view
     */
    static MoneyView of(Money money) {
      return new MoneyView(money.amountMinor(), money.currency().getCurrencyCode());
    }

    /**
     * Converts to an amount.
     *
     * @return the amount
     */
    Money toMoney() {
      return Money.of(amountMinor, currency);
    }
  }
}
