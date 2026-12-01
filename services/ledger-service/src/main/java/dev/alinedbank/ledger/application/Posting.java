package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.Entry;
import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerFailures;
import dev.alinedbank.ledger.domain.Postings;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.ledger.domain.TransactionDraft;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts a balanced transaction. The caller derives the idempotency key from the cause of the
 * transaction, for example {@code payment:{id}:capture}, so a retry of the same request records
 * nothing new and gets the first transaction back. Another movement under a used key is refused.
 *
 * <p>The accounts are locked in a fixed order before their balances are read, so concurrent
 * postings to one account run one after the other and never overdraw it. The key is checked again
 * once the locks are held, so a retry that waited behind its first attempt is answered as a retry
 * rather than judged against the balance the first attempt left.
 */
@Service
public class Posting {

  /**
   * Types recorded only by their own operations: reversing a transaction and capturing a hold, so
   * that every reversal mirrors an original and every capture ends a hold.
   */
  private static final Set<String> OWN_OPERATION_TYPES =
      Set.of(JournalTransaction.REVERSAL, Hold.CAPTURE_TYPE);

  /** Where transactions are recorded. */
  private final Journal journal;

  /** The balances, locked for posting. */
  private final AccountBalances balances;

  /** The known transaction types. */
  private final TransactionTypes types;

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
   * @param types the known transaction types
   * @param clock the source of the effective instant
   * @param ids the source of transaction identifiers
   * @param events where the recorded entries are published
   */
  Posting(
      Journal journal,
      AccountBalances balances,
      TransactionTypes types,
      Clock clock,
      TimeOrderedIds ids,
      LedgerEvents events) {
    this.journal = journal;
    this.balances = balances;
    this.types = types;
    this.clock = clock;
    this.ids = ids;
    this.events = events;
  }

  /**
   * Posts a transaction, or returns the one its key already recorded.
   *
   * @param request what to post
   * @return the transaction, and whether it was recorded earlier under the same key
   * @throws dev.alinedbank.platform.error.DomainException with code {@code invalid_posting}, {@code
   *     unbalanced_transaction}, {@code unknown_transaction_type}, {@code account_not_found},
   *     {@code account_not_open}, {@code insufficient_funds}, {@code idempotency_key_reused} or
   *     {@code ledger_busy}; nothing is recorded then
   */
  @Transactional
  public PostingResult post(PostingRequest request) {
    if (OWN_OPERATION_TYPES.contains(request.type())) {
      throw LedgerFailures.invalidPosting(
          request.type() + " transactions are recorded by their own operation");
    }
    if (!types.exists(request.type())) {
      throw LedgerFailures.unknownTransactionType(request.type());
    }
    // PostgreSQL keeps microseconds: a retry must compare equal to what was stored.
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    JournalTransaction requested = request.asTransaction(ids.next(), now);
    Optional<PostingResult> earlier = earlierAnswer(requested);
    if (earlier.isPresent()) {
      return earlier.get();
    }

    Set<UUID> accountIds = new LinkedHashSet<>();
    request.legs().forEach(leg -> accountIds.add(leg.accountId()));
    Map<UUID, AccountBalance> locked = balances.lockForPosting(accountIds);
    earlier = earlierAnswer(requested);
    if (earlier.isPresent()) {
      return earlier.get();
    }

    TransactionDraft draft =
        JournalTransaction.draft(
            requested.id(), request.idempotencyKey(), request.type(), now, request.externalRef());
    for (Leg leg : request.legs()) {
      AccountBalance balance = locked.get(leg.accountId());
      if (balance == null) {
        throw LedgerFailures.accountNotFound(leg.accountId());
      }
      if (leg.side() == Side.DEBIT) {
        draft.debit(balance.account(), leg.amount());
      } else {
        draft.credit(balance.account(), leg.amount());
      }
    }
    JournalTransaction transaction = draft.post();
    Map<UUID, AccountBalance> after = Postings.apply(locked, transaction);
    if (journal.record(transaction)) {
      events.entriesPosted(transaction, after);
      return new PostingResult(transaction, false);
    }
    return earlierAnswer(transaction)
        .orElseThrow(() -> new IllegalStateException("A used key has no transaction"));
  }

  /**
   * Answers a request whose key was already used: the earlier transaction if it is the same
   * movement, a refusal otherwise.
   *
   * @param requested the transaction the request asks for
   * @return the earlier transaction, or empty if the key is unused
   * @throws dev.alinedbank.platform.error.DomainException {@code idempotency_key_reused}
   */
  private Optional<PostingResult> earlierAnswer(JournalTransaction requested) {
    return journal
        .findByIdempotencyKey(requested.idempotencyKey())
        .map(earlier -> {
          if (!earlier.sameMovementAs(requested)) {
            throw LedgerFailures.idempotencyKeyReused(requested.idempotencyKey());
          }
          return new PostingResult(earlier, true);
        });
  }

  /**
   * A transaction to post.
   *
   * @param idempotencyKey a key derived from the cause of the transaction
   * @param type a transaction type other than {@code REVERSAL} and {@code HOLD_CAPTURE}
   * @param externalRef a reference outside the ledger, if any
   * @param legs the entries, in order
   */
  public record PostingRequest(
      String idempotencyKey, String type, @Nullable String externalRef, List<Leg> legs) {

    /**
     * Copies the legs.
     *
     * @param idempotencyKey the key
     * @param type the type
     * @param externalRef the external reference
     * @param legs the entries
     */
    public PostingRequest {
      legs = List.copyOf(legs);
    }

    /**
     * Builds the transaction the request describes, checked by the domain but not yet against the
     * accounts.
     *
     * @param id the identifier to give it
     * @param effectiveAt when it takes effect
     * @return the transaction
     */
    JournalTransaction asTransaction(UUID id, Instant effectiveAt) {
      List<Entry> entries = new ArrayList<>();
      for (Leg leg : legs) {
        entries.add(new Entry(entries.size() + 1, leg.accountId(), leg.side(), leg.amount()));
      }
      return new JournalTransaction(
          id, idempotencyKey, type, effectiveAt, externalRef, null, entries);
    }
  }

  /**
   * One entry of a transaction to post.
   *
   * @param accountId the ledger account
   * @param side debit or credit
   * @param amount a positive amount in the account's currency
   */
  public record Leg(UUID accountId, Side side, Money amount) {}

  /**
   * The outcome of a posting.
   *
   * @param transaction the recorded transaction
   * @param replayed {@code true} if it was recorded earlier under the same key
   */
  public record PostingResult(JournalTransaction transaction, boolean replayed) {}
}
