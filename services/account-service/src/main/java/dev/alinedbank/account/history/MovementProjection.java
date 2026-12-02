package dev.alinedbank.account.history;

import dev.alinedbank.events.EntryPosted;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Projects the ledger's entries into movements. The ledger account's owner is the account, so an
 * entry lands on the account it names. A movement is stored once per ledger entry: a repeated event
 * changes nothing, besides being skipped by the platform's idempotent consumer already.
 */
@Service
public class MovementProjection {

  /** Movements. */
  private final MovementRepository movements;

  /**
   * Creates the projection.
   *
   * @param movements movements
   */
  MovementProjection(MovementRepository movements) {
    this.movements = movements;
  }

  /**
   * Records an entry as a movement.
   *
   * @param event the ledger's event
   */
  public void record(EntryPosted event) {
    String reverses = event.getReversesTransactionId();
    movements.insert(
        new Movement(
            UUID.fromString(event.getOwnerRef()),
            UUID.fromString(event.getTransactionId()),
            event.getLineNumber(),
            event.getTransactionType(),
            event.getSide(),
            event.getAmountMinor(),
            event.getLedgerBalanceMinor(),
            event.getExternalRef(),
            reverses == null ? null : UUID.fromString(reverses),
            event.getOccurredAt(),
            event.getEffectiveAt()));
  }
}
