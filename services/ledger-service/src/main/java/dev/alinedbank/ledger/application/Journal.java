package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.JournalTransaction;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The journal: where balanced transactions are recorded, never to be changed. The database checks
 * the journal's rules again at commit, so a transaction is only recorded once the surrounding
 * database transaction commits.
 */
public interface Journal {

  /**
   * Records a transaction and its entries, unless its idempotency key is already recorded. A
   * concurrent request with the same key is waited for: if it commits, this call records nothing.
   *
   * @param transaction the transaction, already valid in the domain
   * @return {@code true} if it was recorded; {@code false} if its key already recorded a
   *     transaction, which {@link #findByIdempotencyKey} returns
   * @throws IllegalStateException if no database transaction is active, since the journal's rules
   *     are checked when it commits
   * @throws org.springframework.dao.DuplicateKeyException if the transaction it reverses is already
   *     reversed
   */
  boolean record(JournalTransaction transaction);

  /**
   * Finds a recorded transaction.
   *
   * @param id its identifier
   * @return the transaction with its entries, or empty if none has this identifier
   */
  Optional<JournalTransaction> find(UUID id);

  /**
   * Finds the transaction recorded under an idempotency key.
   *
   * @param idempotencyKey the key
   * @return the transaction with its entries, or empty if the key was never used
   */
  Optional<JournalTransaction> findByIdempotencyKey(String idempotencyKey);

  /**
   * Finds the reversal of a transaction.
   *
   * @param transactionId the reversed transaction
   * @return its reversal, or empty if it was not reversed
   */
  Optional<JournalTransaction> findReversalOf(UUID transactionId);

  /**
   * Lists an account's entries, newest transaction first.
   *
   * @param accountId the account
   * @param after the position to continue after, or {@code null} for the newest entries
   * @param limit the most entries to return
   * @return the entries, with their transactions' type, instants and reference
   */
  List<AccountEntry> entriesOf(UUID accountId, @Nullable EntryPosition after, int limit);
}
