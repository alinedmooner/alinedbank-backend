package dev.alinedbank.ledger.domain;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Applies a transaction to the balances of the accounts it touches, enforcing the ledger's rules.
 */
public final class Postings {

  /** Not instantiable. */
  private Postings() {}

  /**
   * Applies every entry of a transaction.
   *
   * @param balances the current balances, including every account the transaction touches
   * @param transaction the transaction
   * @return all the balances, the touched ones updated
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_open} if an account
   *     does not accept postings, {@code insufficient_funds} if a customer account it reduces would
   *     have a negative available balance
   * @throws IllegalArgumentException if a touched account's balance was not given
   */
  public static Map<UUID, AccountBalance> apply(
      Map<UUID, AccountBalance> balances, JournalTransaction transaction) {
    Map<UUID, AccountBalance> updated = new HashMap<>(balances);
    Set<UUID> reduced = new HashSet<>();
    for (Entry entry : transaction.entries()) {
      AccountBalance balance = updated.get(entry.accountId());
      if (balance == null) {
        throw new IllegalArgumentException("No balance given for account " + entry.accountId());
      }
      LedgerAccount account = balance.account();
      if (account.status() != AccountStatus.OPEN) {
        throw LedgerFailures.accountNotOpen(account.id(), account.status());
      }
      updated.put(entry.accountId(), balance.apply(entry.side(), entry.amount().amountMinor()));
      if (!account.accountClass().increasesWith(entry.side())) {
        reduced.add(entry.accountId());
      }
    }
    for (UUID accountId : reduced) {
      AccountBalance balance = updated.get(accountId);
      if (balance != null && balance.enforcesFunds() && balance.available().isNegative()) {
        throw LedgerFailures.insufficientFunds(accountId);
      }
    }
    return updated;
  }
}
