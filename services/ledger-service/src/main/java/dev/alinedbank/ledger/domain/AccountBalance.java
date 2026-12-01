package dev.alinedbank.ledger.domain;

import dev.alinedbank.platform.money.Money;

/**
 * What an account holds: the totals of its debits and credits, and the amount held by open holds.
 * Immutable; each change returns a new balance.
 *
 * @param account the account
 * @param postedDebitsMinor total of its debit entries, in minor units
 * @param postedCreditsMinor total of its credit entries, in minor units
 * @param heldMinor total of its open holds, in minor units
 */
public record AccountBalance(
    LedgerAccount account, long postedDebitsMinor, long postedCreditsMinor, long heldMinor) {

  /**
   * Checks the totals.
   *
   * @param account the account
   * @param postedDebitsMinor total debits
   * @param postedCreditsMinor total credits
   * @param heldMinor total held
   * @throws IllegalArgumentException if a total is negative
   */
  public AccountBalance {
    if (postedDebitsMinor < 0 || postedCreditsMinor < 0 || heldMinor < 0) {
      throw new IllegalArgumentException("Balance totals are never negative");
    }
  }

  /**
   * Returns the balance of an account with no entries and no holds.
   *
   * @param account the account
   * @return the empty balance
   */
  public static AccountBalance empty(LedgerAccount account) {
    return new AccountBalance(account, 0, 0, 0);
  }

  /**
   * Adds an entry.
   *
   * @param side the entry's side
   * @param amountMinor its amount in minor units
   * @return the new balance
   */
  public AccountBalance apply(Side side, long amountMinor) {
    return side == Side.DEBIT
        ? new AccountBalance(
            account, Math.addExact(postedDebitsMinor, amountMinor), postedCreditsMinor, heldMinor)
        : new AccountBalance(
            account, postedDebitsMinor, Math.addExact(postedCreditsMinor, amountMinor), heldMinor);
  }

  /**
   * Reserves an amount for a hold.
   *
   * @param amountMinor the amount
   * @return the new balance
   */
  public AccountBalance hold(long amountMinor) {
    return new AccountBalance(
        account, postedDebitsMinor, postedCreditsMinor, Math.addExact(heldMinor, amountMinor));
  }

  /**
   * Gives back an amount reserved by a hold.
   *
   * @param amountMinor the amount
   * @return the new balance
   * @throws IllegalArgumentException if more is released than is held
   */
  public AccountBalance release(long amountMinor) {
    return new AccountBalance(
        account, postedDebitsMinor, postedCreditsMinor, Math.subtractExact(heldMinor, amountMinor));
  }

  /**
   * Returns the balance of the account's entries, positive when the account holds value on its
   * normal side.
   *
   * @return credits minus debits for liability, equity and income accounts; debits minus credits
   *     for asset and expense accounts
   */
  public Money ledgerBalance() {
    long normal =
        account.accountClass().normalSide() == Side.CREDIT
            ? Math.subtractExact(postedCreditsMinor, postedDebitsMinor)
            : Math.subtractExact(postedDebitsMinor, postedCreditsMinor);
    return Money.of(normal, account.currency());
  }

  /**
   * Returns what the account can still spend: the ledger balance, less open holds, plus the
   * overdraft limit.
   *
   * @return the available balance
   */
  public Money available() {
    return ledgerBalance()
        .minus(Money.of(heldMinor, account.currency()))
        .plus(Money.of(account.overdraftLimitMinor(), account.currency()));
  }

  /**
   * Tells whether postings and holds must leave the available balance at zero or above. True for
   * customer accounts; the bank's own accounts may go below zero.
   *
   * @return {@code true} for accounts that back a customer's account
   */
  public boolean enforcesFunds() {
    return !account.isSystemAccount();
  }
}
