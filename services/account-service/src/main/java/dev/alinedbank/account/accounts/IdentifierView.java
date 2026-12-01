package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.money.AccountIdentifierKind;

/**
 * An account's domestic number, in wire format.
 *
 * @param kind {@code IBAN} or {@code CLABE}
 * @param value the number, without spaces
 */
record IdentifierView(AccountIdentifierKind kind, String value) {

  /**
   * Maps an account's number.
   *
   * @param account the account
   * @return its number
   */
  static IdentifierView of(Account account) {
    return new IdentifierView(account.product().identifierKind(), account.identifier());
  }
}
