package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.Entry;
import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.HoldStatus;
import dev.alinedbank.ledger.domain.Holds;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerFailures;
import dev.alinedbank.ledger.domain.Postings;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Places, captures, releases and expires holds. Every operation locks the hold's account first,
 * like a posting, so a capture racing a release is decided by whichever takes the lock first, and
 * the other finds the hold already resolved.
 */
@Service
public class HoldOperations {

  /** How many due holds one expiry run resolves at most. */
  public static final int EXPIRY_BATCH = 100;

  /** Where holds are kept. */
  private final HoldStore store;

  /** Where capture transactions are recorded. */
  private final Journal journal;

  /** The balances, locked for posting. */
  private final AccountBalances balances;

  /** The source of the current instant. */
  private final Clock clock;

  /** The source of hold and transaction identifiers. */
  private final TimeOrderedIds ids;

  /** Where the entries of captures are published. */
  private final LedgerEvents events;

  /**
   * Creates the use case.
   *
   * @param store where holds are kept
   * @param journal where capture transactions are recorded
   * @param balances the balances, locked for posting
   * @param clock the source of the current instant
   * @param ids the source of hold and transaction identifiers
   * @param events where the entries of captures are published
   */
  HoldOperations(
      HoldStore store,
      Journal journal,
      AccountBalances balances,
      Clock clock,
      TimeOrderedIds ids,
      LedgerEvents events) {
    this.store = store;
    this.journal = journal;
    this.balances = balances;
    this.clock = clock;
    this.ids = ids;
    this.events = events;
  }

  /**
   * Places a hold, or returns the one its key already placed.
   *
   * @param request what to hold
   * @return the hold, and whether it was placed earlier under the same key
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting}, {@code
   *     account_not_found}, {@code account_not_open}, {@code insufficient_funds}, {@code
   *     idempotency_key_reused} or {@code ledger_busy}
   */
  @Transactional
  public HoldResult place(PlaceHold request) {
    Hold requested =
        new Hold(
            ids.next(),
            request.idempotencyKey(),
            request.accountId(),
            request.amount(),
            request.externalRef(),
            now(),
            request.expiresAt().truncatedTo(ChronoUnit.MICROS),
            HoldStatus.ACTIVE,
            null);
    Optional<HoldResult> earlier = earlierPlacement(requested);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    AccountBalance balance =
        balances.lockForPosting(Set.of(request.accountId())).get(request.accountId());
    if (balance == null) {
      throw LedgerFailures.accountNotFound(request.accountId());
    }
    earlier = earlierPlacement(requested);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    Holds.place(balance, request.amount());
    if (store.place(requested)) {
      return new HoldResult(requested, false);
    }
    return earlierPlacement(requested)
        .orElseThrow(() -> new IllegalStateException("A used key has no hold"));
  }

  /**
   * Captures a hold: records a {@code HOLD_CAPTURE} transaction for at most the held amount and
   * ends the hold. A retry with the same key and amount gets the first capture back.
   *
   * @param holdId the hold
   * @param request what to capture and where to credit it
   * @return the captured hold and its transaction, and whether it was captured earlier
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_found}, {@code
   *     hold_not_active}, {@code capture_exceeds_hold}, {@code account_not_found}, {@code
   *     account_not_open}, {@code idempotency_key_reused} or {@code ledger_busy}
   */
  @Transactional
  public CaptureResult capture(UUID holdId, CaptureHold request) {
    Hold hold = find(holdId);
    Optional<CaptureResult> earlier = earlierCapture(hold, request);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    hold.requireActive();
    Map<UUID, AccountBalance> locked =
        balances.lockForPosting(Set.of(hold.accountId(), request.counterpartyAccountId()));
    hold = find(holdId);
    earlier = earlierCapture(hold, request);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    AccountBalance held = locked.get(hold.accountId());
    AccountBalance counterparty = locked.get(request.counterpartyAccountId());
    if (held == null || counterparty == null) {
      throw LedgerFailures.accountNotFound(request.counterpartyAccountId());
    }
    JournalTransaction capture =
        hold.capture(
            ids.next(),
            request.idempotencyKey(),
            request.amount(),
            held.account(),
            counterparty.account(),
            now());
    Map<UUID, AccountBalance> released = new HashMap<>(locked);
    released.put(hold.accountId(), held.release(hold.amount().amountMinor()));
    Map<UUID, AccountBalance> after = Postings.apply(released, capture);
    if (!journal.record(capture)) {
      throw LedgerFailures.idempotencyKeyReused(request.idempotencyKey());
    }
    events.entriesPosted(capture, after);
    store.resolve(hold.id(), HoldStatus.CAPTURED, capture.id());
    return new CaptureResult(hold.resolve(HoldStatus.CAPTURED, capture.id()), capture, false);
  }

  /**
   * Releases a hold, giving its amount back. Releasing a hold that was already released or expired
   * returns it unchanged.
   *
   * @param holdId the hold
   * @return the hold as it ended
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_found}, {@code
   *     hold_not_active} if it was captured, or {@code ledger_busy}
   */
  @Transactional
  public Hold release(UUID holdId) {
    Hold hold = find(holdId);
    if (alreadyReleased(hold)) {
      return hold;
    }
    hold.requireActive();
    balances.lockForPosting(Set.of(hold.accountId()));
    hold = find(holdId);
    if (alreadyReleased(hold)) {
      return hold;
    }
    Hold resolved = hold.resolve(HoldStatus.RELEASED, null);
    store.resolve(holdId, HoldStatus.RELEASED, null);
    return resolved;
  }

  /**
   * Expires active holds whose expiry has passed, at most {@link #EXPIRY_BATCH} of them.
   *
   * @return how many holds it expired
   */
  @Transactional
  public int expireDue() {
    List<UUID> due = store.dueForExpiry(now(), EXPIRY_BATCH);
    if (due.isEmpty()) {
      return 0;
    }
    Set<UUID> accounts = new HashSet<>();
    due.forEach(id -> store.find(id).ifPresent(hold -> accounts.add(hold.accountId())));
    balances.lockForPosting(accounts);
    int expired = 0;
    for (UUID id : due) {
      Optional<Hold> hold = store.find(id);
      if (hold.isPresent() && hold.get().isActive()) {
        store.resolve(id, HoldStatus.EXPIRED, null);
        expired++;
      }
    }
    return expired;
  }

  /**
   * Returns a hold.
   *
   * @param holdId its identifier
   * @return the hold with its status
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_found}
   */
  @Transactional(readOnly = true)
  public Hold find(UUID holdId) {
    return store.find(holdId).orElseThrow(() -> LedgerFailures.holdNotFound(holdId));
  }

  /**
   * Answers a placement whose key was already used.
   *
   * @param requested the hold the request asks for
   * @return the earlier hold, or empty if the key is unused
   * @throws dev.alinedbank.platform.error.DomainException {@code idempotency_key_reused}
   */
  private Optional<HoldResult> earlierPlacement(Hold requested) {
    return store
        .findByIdempotencyKey(requested.idempotencyKey())
        .map(earlier -> {
          if (!earlier.samePlacementAs(requested)) {
            throw LedgerFailures.idempotencyKeyReused(requested.idempotencyKey());
          }
          return new HoldResult(earlier, true);
        });
  }

  /**
   * Answers a capture of a hold that was already captured: the earlier capture if it has the same
   * key and moves the same money, a refusal otherwise.
   *
   * @param hold the hold
   * @param request the capture asked for
   * @return the earlier capture, or empty if the hold was not captured
   * @throws dev.alinedbank.platform.error.DomainException {@code hold_not_active} if another
   *     request captured it, {@code idempotency_key_reused} if the same key moved other money
   */
  private Optional<CaptureResult> earlierCapture(Hold hold, CaptureHold request) {
    UUID captureId = hold.captureTransactionId();
    if (captureId == null) {
      return Optional.empty();
    }
    JournalTransaction earlier =
        journal
            .find(captureId)
            .orElseThrow(() -> new IllegalStateException("A captured hold has no capture"));
    if (!earlier.idempotencyKey().equals(request.idempotencyKey())) {
      throw LedgerFailures.holdNotActive(hold.id(), hold.status());
    }
    JournalTransaction requested =
        new JournalTransaction(
            UUID.randomUUID(),
            request.idempotencyKey(),
            Hold.CAPTURE_TYPE,
            earlier.effectiveAt(),
            hold.externalRef(),
            null,
            List.of(
                new Entry(1, hold.accountId(), Side.DEBIT, request.amount()),
                new Entry(2, request.counterpartyAccountId(), Side.CREDIT, request.amount())));
    if (!earlier.sameMovementAs(requested)) {
      throw LedgerFailures.idempotencyKeyReused(request.idempotencyKey());
    }
    return Optional.of(new CaptureResult(hold, earlier, true));
  }

  /**
   * Returns the current instant at the precision PostgreSQL keeps, so a retry compares equal to
   * what was stored.
   *
   * @return now, truncated to microseconds
   */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  /**
   * Tells whether a hold already ended without moving money.
   *
   * @param hold the hold
   * @return {@code true} if it was released or expired
   */
  private static boolean alreadyReleased(Hold hold) {
    return hold.status() == HoldStatus.RELEASED || hold.status() == HoldStatus.EXPIRED;
  }

  /**
   * A hold to place.
   *
   * @param idempotencyKey a key derived from the cause, such as {@code card:{authorisation}:hold}
   * @param accountId the account whose available balance is reserved
   * @param amount the amount to reserve
   * @param expiresAt when the hold expires unless resolved before
   * @param externalRef a reference outside the ledger, if any
   */
  public record PlaceHold(
      String idempotencyKey,
      UUID accountId,
      Money amount,
      Instant expiresAt,
      @Nullable String externalRef) {}

  /**
   * The outcome of a placement.
   *
   * @param hold the hold
   * @param replayed {@code true} if it was placed earlier under the same key
   */
  public record HoldResult(Hold hold, boolean replayed) {}

  /**
   * A capture to make.
   *
   * @param idempotencyKey the key of the capture transaction, such as {@code
   *     card:{authorisation}:capture}
   * @param amount the amount to debit, at most the held amount
   * @param counterpartyAccountId the account credited, such as a clearing account
   */
  public record CaptureHold(String idempotencyKey, Money amount, UUID counterpartyAccountId) {}

  /**
   * The outcome of a capture.
   *
   * @param hold the captured hold
   * @param transaction its capture transaction
   * @param replayed {@code true} if it was captured earlier by the same request
   */
  public record CaptureResult(Hold hold, JournalTransaction transaction, boolean replayed) {}
}
