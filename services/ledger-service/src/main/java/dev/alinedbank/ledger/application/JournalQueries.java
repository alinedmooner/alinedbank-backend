package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerFailures;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the journal. */
@Service
@Transactional(readOnly = true)
public class JournalQueries {

  /** The journal. */
  private final Journal journal;

  /**
   * Creates the use case.
   *
   * @param journal the journal
   */
  JournalQueries(Journal journal) {
    this.journal = journal;
  }

  /**
   * Returns a recorded transaction.
   *
   * @param id its identifier
   * @return the transaction with its entries
   * @throws dev.alinedbank.platform.error.DomainException {@code transaction_not_found}
   */
  public JournalTransaction transaction(UUID id) {
    return journal.find(id).orElseThrow(() -> LedgerFailures.transactionNotFound(id));
  }
}
