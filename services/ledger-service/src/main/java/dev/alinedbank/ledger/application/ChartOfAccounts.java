package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.LedgerFailures;
import dev.alinedbank.platform.error.DomainException;
import java.util.Currency;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the chart of accounts: the bank's own accounts per currency. */
@Service
public class ChartOfAccounts {

  /** The ledger accounts. */
  private final LedgerAccounts accounts;

  /**
   * Creates the use case.
   *
   * @param accounts the ledger accounts
   */
  ChartOfAccounts(LedgerAccounts accounts) {
    this.accounts = accounts;
  }

  /**
   * Returns the system accounts of an operating currency.
   *
   * @param currencyCode an ISO 4217 code
   * @return the system accounts, ordered by code
   * @throws DomainException 422 {@code unsupported_currency} if the bank does not operate in it
   */
  @Transactional(readOnly = true)
  public List<LedgerAccount> systemAccounts(String currencyCode) {
    Currency currency;
    try {
      currency = Currency.getInstance(currencyCode);
    } catch (IllegalArgumentException unknown) {
      throw LedgerFailures.unsupportedCurrency(currencyCode);
    }
    if (!accounts.operatingCurrencies().contains(currency)) {
      throw LedgerFailures.unsupportedCurrency(currencyCode);
    }
    return accounts.systemAccounts(currency);
  }
}
