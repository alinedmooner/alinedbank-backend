package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.domain.JournalTransaction;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A recorded transaction.
 *
 * @param id its identifier
 * @param idempotencyKey the key it was recorded under
 * @param type its type
 * @param effectiveAt when it takes effect
 * @param externalRef its reference outside the ledger, if any
 * @param reversesTransactionId the transaction it reverses, if it is a reversal
 * @param entries its entries, in line order
 */
record TransactionView(
    UUID id,
    String idempotencyKey,
    String type,
    Instant effectiveAt,
    @Nullable String externalRef,
    @Nullable UUID reversesTransactionId,
    List<EntryView> entries) {

  /**
   * Maps a transaction.
   *
   * @param transaction the transaction
   * @return its view
   */
  static TransactionView from(JournalTransaction transaction) {
    return new TransactionView(
        transaction.id(),
        transaction.idempotencyKey(),
        transaction.type(),
        transaction.effectiveAt(),
        transaction.externalRef(),
        transaction.reversesTransactionId(),
        transaction.entries().stream().map(EntryView::from).toList());
  }
}
