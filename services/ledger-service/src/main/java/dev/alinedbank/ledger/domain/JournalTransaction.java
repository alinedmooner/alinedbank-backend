package dev.alinedbank.ledger.domain;

import java.time.Instant;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A balanced set of entries recorded together: the only way money moves in the ledger.
 *
 * <p>Every instance is valid: at least two entries, numbered from 1, and debits equal to credits in
 * every currency. Transactions are never changed; {@link #reverse} records the mirror instead.
 *
 * @param id the transaction's identifier
 * @param idempotencyKey a key derived from the cause of the transaction, unique in the ledger, so a
 *     retried request records nothing new
 * @param type a transaction type, for example {@code DEPOSIT}
 * @param effectiveAt when the movement takes effect
 * @param externalRef a reference outside the ledger, such as a payment id, if any
 * @param reversesTransactionId the transaction this one reverses, if it is a reversal
 * @param entries the entries, in line order
 */
public record JournalTransaction(
    UUID id,
    String idempotencyKey,
    String type,
    Instant effectiveAt,
    @Nullable String externalRef,
    @Nullable UUID reversesTransactionId,
    List<Entry> entries) {

  /** Type of reversals. */
  public static final String REVERSAL = "REVERSAL";

  /**
   * Checks the invariants.
   *
   * @param id the identifier
   * @param idempotencyKey the idempotency key
   * @param type the type
   * @param effectiveAt the effective instant
   * @param externalRef the external reference
   * @param reversesTransactionId the reversed transaction
   * @param entries the entries
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting} or {@code
   *     unbalanced_transaction}
   */
  public JournalTransaction {
    requireText(idempotencyKey, "idempotency key");
    requireText(type, "type");
    entries = List.copyOf(entries);
    if (entries.isEmpty()) {
      throw LedgerFailures.invalidPosting("A transaction needs entries");
    }
    Map<Currency, Long> balance = new HashMap<>();
    for (int i = 0; i < entries.size(); i++) {
      Entry entry = entries.get(i);
      if (entry.lineNumber() != i + 1) {
        throw new IllegalArgumentException("Entries are numbered from 1 in order");
      }
      long signed =
          entry.side() == Side.DEBIT ? entry.amount().amountMinor() : -entry.amount().amountMinor();
      balance.merge(entry.amount().currency(), signed, Math::addExact);
    }
    balance.forEach((currency, difference) -> {
      if (difference != 0) {
        throw LedgerFailures.unbalanced(currency.getCurrencyCode());
      }
    });
    if (entries.size() < 2) {
      throw LedgerFailures.invalidPosting("A transaction needs at least two entries");
    }
  }

  /**
   * Starts a transaction.
   *
   * @param id the identifier
   * @param idempotencyKey the key derived from the cause of the transaction
   * @param type the transaction type
   * @param effectiveAt when it takes effect
   * @param externalRef a reference outside the ledger, if any
   * @return a draft to add entries to
   * @throws IllegalArgumentException if the key is blank
   */
  public static TransactionDraft draft(
      UUID id,
      String idempotencyKey,
      String type,
      Instant effectiveAt,
      @Nullable String externalRef) {
    requireText(idempotencyKey, "idempotency key");
    return new TransactionDraft(id, idempotencyKey, type, effectiveAt, externalRef);
  }

  /**
   * Builds the reversal of this transaction: the same amounts on the opposite sides.
   *
   * @param reversalId the reversal's identifier
   * @param idempotencyKey the reversal's idempotency key
   * @param at when the reversal takes effect
   * @return the reversal, not yet posted
   * @throws dev.alinedbank.platform.error.DomainException {@code reversal_of_reversal} if this is a
   *     reversal
   */
  public JournalTransaction reverse(UUID reversalId, String idempotencyKey, Instant at) {
    if (reversesTransactionId != null) {
      throw LedgerFailures.reversalOfReversal(id);
    }
    return new JournalTransaction(
        reversalId,
        idempotencyKey,
        REVERSAL,
        at,
        externalRef,
        id,
        entries.stream().map(Entry::mirrored).toList());
  }

  /**
   * Tells whether another transaction moves the same money: same type, external reference, reversed
   * transaction and entries, in the same order. The identifier, idempotency key and effective
   * instant are ignored, as a retry of the same request gets new ones.
   *
   * @param other the other transaction
   * @return {@code true} if recording either would have the same effect
   */
  public boolean sameMovementAs(JournalTransaction other) {
    return type.equals(other.type)
        && Objects.equals(externalRef, other.externalRef)
        && Objects.equals(reversesTransactionId, other.reversesTransactionId)
        && entries.equals(other.entries);
  }

  /**
   * Fails unless a text is present.
   *
   * @param text the text
   * @param name what it is, for the message
   */
  private static void requireText(String text, String name) {
    if (text.isBlank()) {
      throw new IllegalArgumentException("A transaction needs a " + name);
    }
  }
}
