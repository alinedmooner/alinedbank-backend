package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.HoldStatus;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Holds in memory, keeping the in-memory ledger's held amounts as the database's triggers do. */
final class InMemoryHolds implements HoldStore {

  final Map<UUID, Hold> holds = new LinkedHashMap<>();
  private final InMemoryLedger ledger;

  InMemoryHolds(InMemoryLedger ledger) {
    this.ledger = ledger;
  }

  @Override
  public boolean place(Hold hold) {
    if (findByIdempotencyKey(hold.idempotencyKey()).isPresent()) {
      return false;
    }
    holds.put(hold.id(), hold);
    adjust(hold.accountId(), hold.amount().amountMinor());
    return true;
  }

  @Override
  public Optional<Hold> find(UUID id) {
    return Optional.ofNullable(holds.get(id));
  }

  @Override
  public Optional<Hold> findByIdempotencyKey(String idempotencyKey) {
    return holds.values().stream()
        .filter(hold -> hold.idempotencyKey().equals(idempotencyKey))
        .findFirst();
  }

  @Override
  public void resolve(UUID holdId, HoldStatus outcome, @Nullable UUID captureTransactionId) {
    Hold hold = holds.get(holdId);
    if (hold == null || !hold.isActive()) {
      throw new IllegalStateException("A hold is resolved once");
    }
    holds.put(holdId, hold.resolve(outcome, captureTransactionId));
    adjust(hold.accountId(), -hold.amount().amountMinor());
  }

  @Override
  public List<UUID> dueForExpiry(Instant now, int limit) {
    return holds.values().stream()
        .filter(hold -> hold.isActive() && !hold.expiresAt().isAfter(now))
        .map(Hold::id)
        .limit(limit)
        .toList();
  }

  private void adjust(UUID accountId, long heldMinor) {
    AccountBalance balance = ledger.balances.get(accountId);
    if (balance != null) {
      ledger.balances.put(
          accountId, heldMinor >= 0 ? balance.hold(heldMinor) : balance.release(-heldMinor));
    }
  }
}
