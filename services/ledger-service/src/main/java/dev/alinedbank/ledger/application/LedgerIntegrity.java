package dev.alinedbank.ledger.application;

import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the ledger's stored state says about its own soundness. */
public interface LedgerIntegrity {

  /**
   * Returns, per currency, the sum of all posted debits minus the sum of all posted credits. Every
   * transaction balances, so each value is zero in a sound ledger.
   *
   * @return the imbalance of every currency that has accounts, in minor units
   */
  Map<Currency, Long> imbalanceByCurrency();

  /**
   * Lists accounts whose stored totals disagree with the journal or the active holds.
   *
   * @param limit the most to return
   * @return their identifiers; empty in a sound ledger
   */
  List<UUID> driftingAccounts(int limit);
}
