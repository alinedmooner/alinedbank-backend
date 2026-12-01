package dev.alinedbank.ledger.domain;

import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An amount reserved on an account's available balance until it is captured, released or expires,
 * such as a card authorisation. A capture debits at most the held amount and gives the whole hold
 * back; a hold is resolved once.
 *
 * @param id the hold's identifier
 * @param idempotencyKey a key derived from the cause of the hold, so a retry places nothing new
 * @param accountId the account whose available balance is reserved
 * @param amount the reserved amount, positive, in the account's currency
 * @param externalRef a reference outside the ledger, such as an authorisation id, if any
 * @param placedAt when it was placed
 * @param expiresAt when it expires unless resolved before
 * @param status where it stands
 * @param captureTransactionId the capture transaction, if it was captured
 */
public record Hold(
    UUID id,
    String idempotencyKey,
    UUID accountId,
    Money amount,
    @Nullable String externalRef,
    Instant placedAt,
    Instant expiresAt,
    HoldStatus status,
    @Nullable UUID captureTransactionId) {

  /** Type of the transactions that capture holds. */
  public static final String CAPTURE_TYPE = "HOLD_CAPTURE";

  /**
   * Checks the invariants.
   *
   * @param id the identifier
   * @param idempotencyKey the key
   * @param accountId the account
   * @param amount the amount
   * @param externalRef the external reference
   * @param placedAt when it was placed
   * @param expiresAt when it expires
   * @param status where it stands
   * @param captureTransactionId the capture transaction
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting} for a
   *     non-positive amount or an expiry not after the placement
   * @throws IllegalArgumentException for a blank key, or a capture transaction without the captured
   *     status or the other way round
   */
  public Hold {
    if (idempotencyKey.isBlank()) {
      throw new IllegalArgumentException("A hold needs an idempotency key");
    }
    if (!amount.isPositive()) {
      throw LedgerFailures.invalidPosting("Hold amounts are positive: " + amount);
    }
    if (!expiresAt.isAfter(placedAt)) {
      throw LedgerFailures.invalidPosting("A hold expires after it is placed");
    }
    if ((status == HoldStatus.CAPTURED) != (captureTransactionId != null)) {
      throw new IllegalArgumentException("Only a captured hold has a capture transaction");
    }
  }

  /**
   * Tells whether the hold still reserves its amount.
   *
   * @return {@code true} while it is neither captured, released nor expired
   */
  public boolean isActive() {
    return status == HoldStatus.ACTIVE;
  }

  /**
   * Tells whether another placement reserves the same thing: same account, amount, reference and
   * expiry. The identifier and placement instant are ignored, as a retry gets new ones.
   *
   * @param other the other placement
   * @return {@code true} if placing either would have the same effect
   */
  public boolean samePlacementAs(Hold other) {
    return accountId.equals(other.accountId)
        && amount.equals(other.amount)
        && Objects.equals(externalRef, other.externalRef)
        && expiresAt.equals(other.expiresAt);
  }

  /**
   * Builds the transaction that captures this hold: a debit of the held account and a credit of the
   * counterparty, for at most the held amount. Recording it ends the hold, whose whole amount is
   * given back.
   *
   * @param transactionId the transaction's identifier
   * @param idempotencyKey the transaction's idempotency key
   * @param captured the amount to debit
   * @param heldAccount the hold's account
   * @param counterparty the account credited, such as a clearing account
   * @param at when the capture takes effect
   * @return the capture transaction, carrying the hold's external reference
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_active}, {@code
   *     capture_exceeds_hold} or {@code invalid_posting}
   * @throws IllegalArgumentException if {@code heldAccount} is not the hold's account
   */
  public JournalTransaction capture(
      UUID transactionId,
      String idempotencyKey,
      Money captured,
      LedgerAccount heldAccount,
      LedgerAccount counterparty,
      Instant at) {
    requireActive();
    if (!heldAccount.id().equals(accountId)) {
      throw new IllegalArgumentException("A hold is captured from its own account");
    }
    if (!captured.currency().equals(amount.currency())) {
      throw LedgerFailures.invalidPosting("The hold is in " + amount.currency());
    }
    if (captured.isGreaterThan(amount)) {
      throw LedgerFailures.captureExceedsHold(id);
    }
    return JournalTransaction.draft(transactionId, idempotencyKey, CAPTURE_TYPE, at, externalRef)
        .debit(heldAccount, captured)
        .credit(counterparty, captured)
        .post();
  }

  /**
   * Ends the hold.
   *
   * @param outcome how it ends: captured, released or expired
   * @param captureId the capture transaction, for a capture
   * @return the resolved hold
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_active} if it already
   *     ended
   * @throws IllegalArgumentException if the outcome is {@code ACTIVE}
   */
  public Hold resolve(HoldStatus outcome, @Nullable UUID captureId) {
    if (outcome == HoldStatus.ACTIVE) {
      throw new IllegalArgumentException("A hold is resolved as captured, released or expired");
    }
    requireActive();
    return new Hold(
        id,
        idempotencyKey,
        accountId,
        amount,
        externalRef,
        placedAt,
        expiresAt,
        outcome,
        captureId);
  }

  /**
   * Fails unless the hold is active.
   *
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_active}
   */
  public void requireActive() {
    if (!isActive()) {
      throw LedgerFailures.holdNotActive(id, status);
    }
  }
}
