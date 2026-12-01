package dev.alinedbank.account.ledger;

import java.util.Currency;
import java.util.UUID;

/** What account-service asks of the ledger, the book of record of every account's money. */
public interface Ledger {

  /**
   * Opens the ledger account behind an account, or returns the one it already has: the ledger opens
   * one account per owner, so a retry is safe.
   *
   * @param ownerRef the account of account-service
   * @param currency its currency
   * @return the ledger account's identifier
   * @throws dev.alinedbank.platform.error.DomainException {@code ledger_unavailable} if the ledger
   *     fails or does not answer
   */
  UUID openAccount(UUID ownerRef, Currency currency);

  /**
   * Reads a ledger account's balances, as committed.
   *
   * @param ledgerAccountId the ledger account
   * @return its balances
   * @throws dev.alinedbank.platform.error.DomainException {@code ledger_unavailable} if the ledger
   *     fails or does not answer
   */
  LedgerBalance balance(UUID ledgerAccountId);
}
