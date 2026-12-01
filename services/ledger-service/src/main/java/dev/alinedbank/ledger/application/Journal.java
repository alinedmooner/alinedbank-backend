package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.JournalTransaction;
import java.util.Optional;
import java.util.UUID;

/**
 * The journal: where balanced transactions are recorded, never to be changed. The database checks
 * the journal's rules again at commit, so a transaction is only recorded once the surrounding
 * database transaction commits.
 */
public interface Journal {

  /**
   * Records a transaction and its entries.
   *
   * @param transaction the transaction, already valid in the domain
   * @throws IllegalStateException if no database transaction is active, since the journal's rules
   *     are checked when it commits
   * @throws org.springframework.dao.DuplicateKeyException if its idempotency key is already
   *     recorded, or the transaction it reverses is already reversed
   */
  void record(JournalTransaction transaction);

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
}
