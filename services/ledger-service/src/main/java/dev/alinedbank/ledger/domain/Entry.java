package dev.alinedbank.ledger.domain;

import dev.alinedbank.platform.money.Money;
import java.util.UUID;

/**
 * One line of a journal transaction: an amount on one side of one account. Entries are never
 * changed; a correction is a new transaction.
 *
 * @param lineNumber position in its transaction, from 1
 * @param accountId the ledger account
 * @param side debit or credit
 * @param amount a positive amount in the account's currency
 */
public record Entry(int lineNumber, UUID accountId, Side side, Money amount) {

  /**
   * Checks the line number and the amount.
   *
   * @param lineNumber position in its transaction
   * @param accountId the ledger account
   * @param side debit or credit
   * @param amount the amount
   * @throws dev.alinedbank.platform.error.DomainException {@code invalid_posting} for a
   *     non-positive amount
   * @throws IllegalArgumentException for a line number below 1
   */
  public Entry {
    if (lineNumber < 1) {
      throw new IllegalArgumentException("Line numbers start at 1: " + lineNumber);
    }
    if (!amount.isPositive()) {
      throw LedgerFailures.invalidPosting("Entry amounts are positive: " + amount);
    }
  }

  /**
   * Returns the same amount on the other side, for a reversal.
   *
   * @return the mirrored entry
   */
  Entry mirrored() {
    return new Entry(lineNumber, accountId, side.opposite(), amount);
  }
}
