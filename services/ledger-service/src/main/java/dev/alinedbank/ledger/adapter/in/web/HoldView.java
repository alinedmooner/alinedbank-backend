package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.HoldStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A hold.
 *
 * @param id its identifier
 * @param idempotencyKey the key it was placed under
 * @param accountId the account whose available balance it reserves
 * @param amount the reserved amount
 * @param externalRef its reference outside the ledger, if any
 * @param placedAt when it was placed
 * @param expiresAt when it expires unless resolved before
 * @param status {@code ACTIVE}, {@code CAPTURED}, {@code RELEASED} or {@code EXPIRED}
 * @param captureTransactionId its capture transaction, if captured
 */
record HoldView(
    UUID id,
    String idempotencyKey,
    UUID accountId,
    MoneyView amount,
    @Nullable String externalRef,
    Instant placedAt,
    Instant expiresAt,
    HoldStatus status,
    @Nullable UUID captureTransactionId) {

  /**
   * Maps a hold.
   *
   * @param hold the hold
   * @return its view
   */
  static HoldView from(Hold hold) {
    return new HoldView(
        hold.id(),
        hold.idempotencyKey(),
        hold.accountId(),
        MoneyView.from(hold.amount()),
        hold.externalRef(),
        hold.placedAt(),
        hold.expiresAt(),
        hold.status(),
        hold.captureTransactionId());
  }
}
