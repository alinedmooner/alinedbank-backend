package dev.alinedbank.ledger.domain;

import dev.alinedbank.platform.money.Money;

/** The rules for placing a hold on an account. */
public final class Holds {

  /** Not instantiable. */
  private Holds() {}

  /**
   * Reserves an amount on an account's available balance.
   *
   * @param balance the account's balance
   * @param amount a positive amount in the account's currency
   * @return the balance with the amount held
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting}, {@code
   *     account_not_open}, or {@code insufficient_funds} if a customer cannot afford it
   */
  public static AccountBalance place(AccountBalance balance, Money amount) {
    LedgerAccount account = balance.account();
    if (!amount.isPositive()) {
      throw LedgerFailures.invalidPosting("Hold amounts are positive: " + amount);
    }
    if (!amount.currency().equals(account.currency())) {
      throw LedgerFailures.invalidPosting(
          "Account "
              + account.code()
              + " is in "
              + account.currency()
              + ", not "
              + amount.currency());
    }
    if (account.status() != AccountStatus.OPEN) {
      throw LedgerFailures.accountNotOpen(account.id(), account.status());
    }
    AccountBalance held = balance.hold(amount.amountMinor());
    if (held.enforcesFunds() && held.available().isNegative()) {
      throw LedgerFailures.insufficientFunds(account.id());
    }
    return held;
  }
}
