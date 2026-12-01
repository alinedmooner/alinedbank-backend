package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.domain.Entry;
import dev.alinedbank.ledger.domain.Side;
import java.util.UUID;

/**
 * A recorded entry.
 *
 * @param lineNumber its position, from 1
 * @param accountId the ledger account
 * @param side {@code DEBIT} or {@code CREDIT}
 * @param amount the amount
 */
record EntryView(int lineNumber, UUID accountId, Side side, MoneyView amount) {

  /**
   * Maps an entry.
   *
   * @param entry the entry
   * @return its view
   */
  static EntryView from(Entry entry) {
    return new EntryView(
        entry.lineNumber(), entry.accountId(), entry.side(), MoneyView.from(entry.amount()));
  }
}
