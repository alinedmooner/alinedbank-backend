package dev.alinedbank.account.history;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A movement as the front-end's {@code Transaction} schema describes it. Every movement here is
 * booked: pending card authorisations come with the card service.
 *
 * @param id the movement's identifier: its ledger transaction and entry
 * @param status {@code BOOKED}, or {@code REVERSED} when a reversal cancelled it
 * @param direction {@code CREDIT} (money in) or {@code DEBIT} (money out)
 * @param amount the amount, always positive
 * @param description what it is
 * @param createdAt when it happened
 * @param bookedAt when the ledger recorded it
 * @param valueDate the date it takes effect, in the account's time zone
 * @param reference its reference outside the bank, if any
 * @param balanceAfter the ledger balance after it
 * @param transactionId its ledger transaction, for the cursor
 * @param lineNumber its entry, for the cursor
 */
record TransactionView(
    String id,
    String status,
    String direction,
    Amount amount,
    String description,
    Instant createdAt,
    Instant bookedAt,
    LocalDate valueDate,
    @Nullable String reference,
    Amount balanceAfter,
    @JsonIgnore UUID transactionId,
    @JsonIgnore int lineNumber) {

  /**
   * Maps a movement.
   *
   * @param movement the movement
   * @return its view
   */
  static TransactionView of(MovementView movement) {
    return new TransactionView(
        movement.transactionId() + "-" + movement.lineNumber(),
        movement.reversed() ? "REVERSED" : "BOOKED",
        movement.direction(),
        new Amount(movement.amountMinor(), movement.currency()),
        movement.description(),
        movement.bookedAt(),
        movement.bookedAt(),
        movement.valueDate(),
        movement.reference(),
        new Amount(movement.balanceAfterMinor(), movement.currency()),
        movement.transactionId(),
        movement.lineNumber());
  }

  /**
   * An amount, as in the front-end's money convention.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record Amount(long amountMinor, String currency) {}
}
