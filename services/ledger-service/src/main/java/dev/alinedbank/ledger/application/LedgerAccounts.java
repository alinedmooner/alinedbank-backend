package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.LedgerAccount;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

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

  /**
   * Finds an account.
   *
   * @param id its identifier
   * @return the account, or empty if the ledger has none with this identifier
   */
  Optional<LedgerAccount> find(UUID id);

  /**
   * Finds the customer ledger account of an owner.
   *
   * @param ownerRef the owner, an account of account-service
   * @return the account, or empty if the owner has none
   */
  Optional<LedgerAccount> findByOwner(UUID ownerRef);

  /**
   * Opens a customer ledger account, unless its owner already has one.
   *
   * @param account the account, with an owner
   * @return {@code true} if it was opened; {@code false} if the owner already had an account
   */
  boolean open(LedgerAccount account);

  /**
   * Reads an account's stored balance, without locking it.
   *
   * @param id the account
   * @return the account with its balance, or empty if the ledger has none with this identifier
   */
  Optional<AccountBalance> balance(UUID id);
}
