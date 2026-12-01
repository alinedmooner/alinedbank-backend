package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.LedgerFailures;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opens customer ledger accounts and reads any account, its balance and its history. Opening is
 * idempotent by the owner, account-service's own identifier, which has at most one ledger account.
 */
@Service
public class CustomerAccounts {

  /** Purpose of customer accounts. */
  private static final String CUSTOMER = "CUSTOMER";

  /** The accounts. */
  private final LedgerAccounts accounts;

  /** The journal, for the history. */
  private final Journal journal;

  /** The source of account identifiers. */
  private final TimeOrderedIds ids;

  /**
   * Creates the use case.
   *
   * @param accounts the accounts
   * @param journal the journal, for the history
   * @param ids the source of account identifiers
   */
  CustomerAccounts(LedgerAccounts accounts, Journal journal, TimeOrderedIds ids) {
    this.accounts = accounts;
    this.journal = journal;
    this.ids = ids;
  }

  /**
   * Opens the ledger account of an owner, or returns the one it already has.
   *
   * @param ownerRef the owner, an account of account-service
   * @param currencyCode the account's currency
   * @return the account, and whether it was opened earlier
   * @throws dev.alinedbank.platform.error.DomainException {@code unsupported_currency}, or {@code
   *     owner_has_account} if the owner has an account in another currency
   */
  @Transactional
  public OpenResult open(UUID ownerRef, String currencyCode) {
    Currency currency = operating(currencyCode);
    Optional<OpenResult> earlier = earlier(ownerRef, currency);
    if (earlier.isPresent()) {
      return earlier.get();
    }
    LedgerAccount account =
        new LedgerAccount(
            ids.next(),
            "CUS." + ownerRef,
            CUSTOMER,
            AccountClass.LIABILITY,
            currency,
            ownerRef,
            0,
            AccountStatus.OPEN);
    if (accounts.open(account)) {
      return new OpenResult(account, false);
    }
    return earlier(ownerRef, currency)
        .orElseThrow(() -> new IllegalStateException("An owner without an account was refused"));
  }

  /**
   * Returns an account.
   *
   * @param id its identifier
   * @return the account
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_found} (404)
   */
  @Transactional(readOnly = true)
  public LedgerAccount account(UUID id) {
    return accounts.find(id).orElseThrow(() -> LedgerFailures.noSuchAccount(id));
  }

  /**
   * Returns an account's balance, as committed; it does not wait for postings in progress.
   *
   * @param id the account
   * @return the account with its balance
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_found} (404)
   */
  @Transactional(readOnly = true)
  public AccountBalance balance(UUID id) {
    return accounts.balance(id).orElseThrow(() -> LedgerFailures.noSuchAccount(id));
  }

  /**
   * Returns a page of an account's entries, newest first.
   *
   * @param id the account
   * @param after where the previous page ended, or {@code null} for the first page
   * @param limit the most entries to return
   * @return the entries
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_found} (404)
   */
  @Transactional(readOnly = true)
  public List<AccountEntry> entries(UUID id, @Nullable EntryPosition after, int limit) {
    account(id);
    return journal.entriesOf(id, after, limit);
  }

  /**
   * Answers an owner that already has an account: that account if it is in the same currency, a
   * refusal otherwise.
   *
   * @param ownerRef the owner
   * @param currency the currency asked for
   * @return the account, or empty if the owner has none
   */
  private Optional<OpenResult> earlier(UUID ownerRef, Currency currency) {
    return accounts
        .findByOwner(ownerRef)
        .map(existing -> {
          if (!existing.currency().equals(currency)) {
            throw LedgerFailures.ownerHasAccount(ownerRef);
          }
          return new OpenResult(existing, true);
        });
  }

  /**
   * Resolves a currency the bank operates in.
   *
   * @param currencyCode the ISO 4217 code
   * @return the currency
   * @throws dev.alinedbank.platform.error.DomainException {@code unsupported_currency}
   */
  private Currency operating(String currencyCode) {
    Currency currency;
    try {
      currency = Currency.getInstance(currencyCode);
    } catch (IllegalArgumentException unknown) {
      throw LedgerFailures.unsupportedCurrency(currencyCode);
    }
    if (!accounts.operatingCurrencies().contains(currency)) {
      throw LedgerFailures.unsupportedCurrency(currencyCode);
    }
    return currency;
  }

  /**
   * The outcome of opening an account.
   *
   * @param account the account
   * @param replayed {@code true} if the owner already had it
   */
  public record OpenResult(LedgerAccount account, boolean replayed) {}
}
