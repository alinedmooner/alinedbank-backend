package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.AccountBalances;
import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.LedgerFailures;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Locks ledger accounts with {@code SELECT … FOR NO KEY UPDATE} in identifier order, under a
 * transaction-local {@code lock_timeout}, then reads them with their {@code account_balance} rows.
 * The account row is the lock, so postings also wait for changes of status or overdraft limit.
 */
@Repository
class JdbcAccountBalances implements AccountBalances {

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /** The lock timeout. */
  private final PersistenceProperties properties;

  /**
   * Creates the adapter.
   *
   * @param jdbc runs the statements
   * @param properties the lock timeout
   */
  JdbcAccountBalances(JdbcClient jdbc, PersistenceProperties properties) {
    this.jdbc = jdbc;
    this.properties = properties;
  }

  @Override
  public Map<UUID, AccountBalance> lockForPosting(Set<UUID> accountIds) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("Locks for posting last until a database transaction ends");
    }
    if (accountIds.isEmpty()) {
      return Map.of();
    }
    jdbc.sql("SELECT set_config('lock_timeout', ?, true)")
        .param(properties.lockTimeout().toMillis() + "ms")
        .query(String.class)
        .single();
    List<UUID> locked;
    try {
      locked =
          jdbc.sql("SELECT id FROM ledger_account WHERE id IN (:ids) ORDER BY id FOR NO KEY UPDATE")
              .param("ids", accountIds)
              .query((row, number) -> row.getObject("id", UUID.class))
              .list();
    } catch (PessimisticLockingFailureException timedOut) {
      throw LedgerFailures.busy();
    }
    if (locked.isEmpty()) {
      return Map.of();
    }
    // A new statement, so it sees every posting that committed while this one waited for the locks.
    return jdbc
        .sql(
            """
            SELECT a.id, a.code, a.purpose_code, p.class_code, a.currency_code, a.owner_ref,
                   a.overdraft_limit_minor, a.status,
                   b.posted_debits_minor, b.posted_credits_minor, b.held_minor
            FROM ledger_account a
            JOIN account_purpose p ON p.code = a.purpose_code
            JOIN account_balance b ON b.account_id = a.id
            WHERE a.id IN (:ids)
            """)
        .param("ids", locked)
        .query((row, number) ->
            new AccountBalance(
                JdbcLedgerAccounts.account(row),
                row.getLong("posted_debits_minor"),
                row.getLong("posted_credits_minor"),
                row.getLong("held_minor")))
        .list()
        .stream()
        .collect(Collectors.toUnmodifiableMap(balance -> balance.account().id(), b -> b));
  }
}
