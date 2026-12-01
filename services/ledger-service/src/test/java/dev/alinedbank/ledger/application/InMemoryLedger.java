package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.Postings;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The journal and the balances in memory, for tests of the use cases. Recording a transaction
 * applies it to the balances, as the database does.
 */
final class InMemoryLedger implements Journal, AccountBalances {

  final Map<String, JournalTransaction> byKey = new LinkedHashMap<>();
  final Map<UUID, AccountBalance> balances = new HashMap<>();

  /** A transaction a concurrent request records just before this one does. */
  private @Nullable JournalTransaction concurrent;

  /** What a concurrent request does while this one waits for its locks. */
  private Runnable whileLocking = () -> {};

  void open(LedgerAccount account) {
    balances.put(account.id(), AccountBalance.empty(account));
  }

  void recordConcurrently(JournalTransaction transaction) {
    concurrent = transaction;
  }

  /** Runs an action, as another request would, the next time accounts are locked. */
  void whileLocking(Runnable action) {
    whileLocking = action;
  }

  @Override
  public boolean record(JournalTransaction transaction) {
    JournalTransaction other = concurrent;
    if (other != null) {
      concurrent = null;
      byKey.put(other.idempotencyKey(), other);
    }
    if (byKey.containsKey(transaction.idempotencyKey())) {
      return false;
    }
    balances.putAll(Postings.apply(balances, transaction));
    byKey.put(transaction.idempotencyKey(), transaction);
    return true;
  }

  @Override
  public Optional<JournalTransaction> find(UUID id) {
    return byKey.values().stream().filter(transaction -> transaction.id().equals(id)).findFirst();
  }

  @Override
  public Optional<JournalTransaction> findByIdempotencyKey(String idempotencyKey) {
    return Optional.ofNullable(byKey.get(idempotencyKey));
  }

  @Override
  public Optional<JournalTransaction> findReversalOf(UUID transactionId) {
    return byKey.values().stream()
        .filter(transaction -> transactionId.equals(transaction.reversesTransactionId()))
        .findFirst();
  }

  @Override
  public List<AccountEntry> entriesOf(UUID accountId, @Nullable EntryPosition after, int limit) {
    throw new UnsupportedOperationException("Not needed by the use cases under test");
  }

  @Override
  public Map<UUID, AccountBalance> lockForPosting(Set<UUID> accountIds) {
    Runnable concurrentAction = whileLocking;
    whileLocking = () -> {};
    concurrentAction.run();
    Map<UUID, AccountBalance> locked = new HashMap<>();
    accountIds.forEach(id -> {
      AccountBalance balance = balances.get(id);
      if (balance != null) {
        locked.put(id, balance);
      }
    });
    return locked;
  }
}
