package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.JournalTransaction;
import java.util.Map;
import java.util.UUID;

/**
 * The facts the ledger publishes. Called inside the database transaction that records them, so a
 * fact is published if and only if it happened.
 */
@FunctionalInterface
public interface LedgerEvents {

  /**
   * Publishes the entries of a recorded transaction that concern customers.
   *
   * @param transaction the recorded transaction
   * @param balancesAfter the balances of the accounts it touched, after it
   */
  void entriesPosted(JournalTransaction transaction, Map<UUID, AccountBalance> balancesAfter);
}
