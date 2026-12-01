package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One line of an account's history: an entry with what its transaction says about it.
 *
 * @param transactionId the transaction
 * @param lineNumber the entry's position in it
 * @param type the transaction's type
 * @param effectiveAt when the transaction takes effect
 * @param recordedAt when the journal recorded it
 * @param side debit or credit
 * @param amount the amount, in the account's currency
 * @param externalRef the transaction's reference outside the ledger, if any
 */
public record AccountEntry(
    UUID transactionId,
    int lineNumber,
    String type,
    Instant effectiveAt,
    Instant recordedAt,
    Side side,
    Money amount,
    @Nullable String externalRef) {

  /**
   * Returns where this entry stands in the history, to continue after it.
   *
   * @return its position
   */
  public EntryPosition position() {
    return new EntryPosition(transactionId, lineNumber);
  }
}
