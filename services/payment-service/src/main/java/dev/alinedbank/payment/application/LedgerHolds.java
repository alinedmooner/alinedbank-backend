package dev.alinedbank.payment.application;

import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.UUID;

/** The ledger's holds: funds reserved for a payment until it is captured or released. */
public interface LedgerHolds {

  /**
   * Reserves funds, once per key.
   *
   * @param idempotencyKey the ledger's key; the same key returns the same hold
   * @param ledgerAccountId the account whose funds are held
   * @param amount the amount
   * @param expiresAt when the ledger releases the hold on its own
   * @param externalRef the payment's reference
   * @return the hold
   * @throws dev.alinedbank.platform.error.DomainException {@code insufficient_funds}, {@code
   *     account_not_open} or {@code ledger_unavailable}
   */
  UUID place(
      String idempotencyKey,
      UUID ledgerAccountId,
      Money amount,
      Instant expiresAt,
      String externalRef);

  /**
   * Moves held funds to another account, once per key.
   *
   * @param hold the hold
   * @param idempotencyKey the ledger's key
   * @param amount the amount moved
   * @param counterpartyLedgerAccountId the account credited
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_active}, {@code
   *     account_not_open} or {@code ledger_unavailable}
   */
  void capture(UUID hold, String idempotencyKey, Money amount, UUID counterpartyLedgerAccountId);

  /**
   * Releases held funds. A hold that is no longer active needs nothing.
   *
   * @param hold the hold
   * @throws dev.alinedbank.platform.error.DomainException {@code ledger_unavailable}
   */
  void release(UUID hold);
}
