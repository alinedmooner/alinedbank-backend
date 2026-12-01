package dev.alinedbank.ledger.domain;

import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A transaction being written: entries are added one by one and checked against their accounts,
 * then {@link #post()} checks the whole and returns the transaction.
 */
public final class TransactionDraft {

  /** The transaction's identifier. */
  private final UUID id;

  /** Its idempotency key. */
  private final String idempotencyKey;

  /** Its type. */
  private final String type;

  /** When it takes effect. */
  private final Instant effectiveAt;

  /** Its external reference, if any. */
  private final @Nullable String externalRef;

  /** The entries added so far. */
  private final List<Entry> entries = new ArrayList<>();

  /**
   * Starts a draft.
   *
   * @param id the identifier
   * @param idempotencyKey the idempotency key
   * @param type the type
   * @param effectiveAt when it takes effect
   * @param externalRef the external reference
   */
  TransactionDraft(
      UUID id,
      String idempotencyKey,
      String type,
      Instant effectiveAt,
      @Nullable String externalRef) {
    this.id = id;
    this.idempotencyKey = idempotencyKey;
    this.type = type;
    this.effectiveAt = effectiveAt;
    this.externalRef = externalRef;
  }

  /**
   * Adds a debit.
   *
   * @param account the account debited
   * @param amount a positive amount in the account's currency
   * @return this draft
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting}
   */
  public TransactionDraft debit(LedgerAccount account, Money amount) {
    return add(account, Side.DEBIT, amount);
  }

  /**
   * Adds a credit.
   *
   * @param account the account credited
   * @param amount a positive amount in the account's currency
   * @return this draft
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting}
   */
  public TransactionDraft credit(LedgerAccount account, Money amount) {
    return add(account, Side.CREDIT, amount);
  }

  /**
   * Checks the whole transaction and returns it.
   *
   * @return the transaction
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting} or {@code
   *     unbalanced_transaction}
   */
  public JournalTransaction post() {
    return new JournalTransaction(
        id, idempotencyKey, type, effectiveAt, externalRef, null, entries);
  }

  /**
   * Adds an entry after checking it against its account.
   *
   * @param account the account
   * @param side the side
   * @param amount the amount
   * @return this draft
   */
  private TransactionDraft add(LedgerAccount account, Side side, Money amount) {
    if (!amount.currency().equals(account.currency())) {
      throw LedgerFailures.invalidPosting(
          "Account "
              + account.code()
              + " is in "
              + account.currency()
              + ", not "
              + amount.currency());
    }
    entries.add(new Entry(entries.size() + 1, account.id(), side, amount));
    return this;
  }
}
