package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The stored balances of ledger accounts, locked for posting. */
public interface AccountBalances {

  /**
   * Locks accounts until the surrounding database transaction ends, always in the same order so
   * that concurrent postings never deadlock, then reads them with their balances. Balances read
   * after the lock include every posting that committed before it.
   *
   * @param accountIds the accounts a posting touches
   * @return the accounts found with their balances, by identifier; unknown identifiers are absent
   * @throws dev.alinedbank.platform.error.DomainException {@code ledger_busy} if the accounts stay
   *     locked by other postings for longer than the lock timeout
   */
  Map<UUID, AccountBalance> lockForPosting(Set<UUID> accountIds);
}
