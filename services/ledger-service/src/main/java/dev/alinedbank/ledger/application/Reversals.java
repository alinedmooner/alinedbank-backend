package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerFailures;
import dev.alinedbank.ledger.domain.Postings;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reverses transactions. A reversal is the exact mirror of its original and is recorded once,
 * idempotently by its own key; it follows the same rules as any posting, so it never overdraws a
 * customer who already spent the money.
 */
@Service
public class Reversals {

  /** Where transactions are recorded. */
  private final Journal journal;

  /** The balances, locked for posting. */
  private final AccountBalances balances;

  /** The source of the effective instant. */
  private final Clock clock;

  /** The source of transaction identifiers. */
  private final TimeOrderedIds ids;

  /** Where the recorded entries are published. */
  private final LedgerEvents events;

  /**
   * Creates the use case.
   *
   * @param journal where transactions are recorded
   * @param balances the balances, locked for posting
   * @param clock the source of the effective instant
   * @param ids the source of transaction identifiers
   * @param events where the recorded entries are published
   */
  Reversals(
      Journal journal,
      AccountBalances balances,
      Clock clock,
      TimeOrderedIds ids,
      LedgerEvents events) {
    this.journal = journal;
    this.balances = balances;
    this.clock = clock;
    this.ids = ids;
    this.events = events;
  }

  /**
   * Reverses a transaction, or returns the reversal its key already recorded.
   *
   * @param transactionId the transaction to reverse
   * @param idempotencyKey the reversal's key, derived from its cause
   * @return the reversal, and whether it was recorded earlier under the same key
   * @throws dev.alinedbank.platform.error.DomainException {@code transaction_not_found}, {@code
   *     reversal_of_reversal}, {@code already_reversed}, {@code idempotency_key_reused}, {@code
   *     account_not_open}, {@code insufficient_funds} or {@code ledger_busy}
   */
  @Transactional
  public Posting.PostingResult reverse(UUID transactionId, String idempotencyKey) {
    JournalTransaction original =
        journal
            .find(transactionId)
            .orElseThrow(() -> LedgerFailures.transactionNotFound(transactionId));
    Optional<Posting.PostingResult> earlier = earlierReversal(original, idempotencyKey);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    JournalTransaction reversal =
        original.reverse(
            ids.next(), idempotencyKey, clock.instant().truncatedTo(ChronoUnit.MICROS));
    Set<UUID> accountIds = new LinkedHashSet<>();
    original.entries().forEach(entry -> accountIds.add(entry.accountId()));
    Map<UUID, AccountBalance> locked = balances.lockForPosting(accountIds);
    earlier = earlierReversal(original, idempotencyKey);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    Map<UUID, AccountBalance> after = Postings.apply(locked, reversal);
    if (journal.record(reversal)) {
      events.entriesPosted(reversal, after);
      return new Posting.PostingResult(reversal, false);
    }
    return earlierReversal(original, idempotencyKey)
        .orElseThrow(() -> LedgerFailures.idempotencyKeyReused(idempotencyKey));
  }

  /**
   * Answers a reversal that may already exist: under the same key, the earlier reversal if it
   * reverses the same transaction; under another key, a refusal.
   *
   * @param original the transaction to reverse
   * @param idempotencyKey the reversal's key
   * @return the earlier reversal, or empty if there is none
   * @throws dev.alinedbank.platform.error.DomainException {@code idempotency_key_reused} or {@code
   *     already_reversed}
   */
  private Optional<Posting.PostingResult> earlierReversal(
      JournalTransaction original, String idempotencyKey) {
    Optional<JournalTransaction> underKey = journal.findByIdempotencyKey(idempotencyKey);
    if (underKey.isPresent()) {
      if (!original.id().equals(underKey.get().reversesTransactionId())) {
        throw LedgerFailures.idempotencyKeyReused(idempotencyKey);
      }
      return Optional.of(new Posting.PostingResult(underKey.get(), true));
    }
    if (journal.findReversalOf(original.id()).isPresent()) {
      throw LedgerFailures.alreadyReversed(original.id());
    }
    return Optional.empty();
  }
}
