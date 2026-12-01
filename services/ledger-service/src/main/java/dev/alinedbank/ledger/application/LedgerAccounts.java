package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.LedgerAccount;
import java.util.Currency;
import java.util.List;
import java.util.Set;

/** Port to the ledger accounts, implemented by the persistence adapter. */
public interface LedgerAccounts {

  /**
   * Returns the bank's own accounts in a currency.
   *
   * @param currency the currency
   * @return the system accounts, ordered by code
   */
  List<LedgerAccount> systemAccounts(Currency currency);

  /**
   * Returns the currencies the bank operates in: those with system accounts.
   *
   * @return the operating currencies
   */
  Set<Currency> operatingCurrencies();
}
