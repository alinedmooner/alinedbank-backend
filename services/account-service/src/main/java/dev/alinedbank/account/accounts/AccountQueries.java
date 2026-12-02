package dev.alinedbank.account.accounts;

import dev.alinedbank.account.ledger.Ledger;
import dev.alinedbank.account.ledger.LedgerBalance;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Reads accounts: a customer's own, with their balances from the ledger, and any account for other
 * services. The ledger is asked outside any database transaction.
 */
@Service
public class AccountQueries {

  /** Accounts. */
  private final AccountRepository accounts;

  /** The ledger, for balances. */
  private final Ledger ledger;

  /**
   * Creates the service.
   *
   * @param accounts accounts
   * @param ledger the ledger, for balances
   */
  AccountQueries(AccountRepository accounts, Ledger ledger) {
    this.accounts = accounts;
    this.ledger = ledger;
  }

  /**
   * Lists a customer's accounts with their balances.
   *
   * @param customerRef the customer
   * @return the accounts, oldest first
   * @throws dev.alinedbank.platform.error.DomainException {@code ledger_unavailable}
   */
  public List<AccountWithBalance> accountsOf(UUID customerRef) {
    return accounts.ofCustomer(customerRef).stream()
        .map(account -> new AccountWithBalance(account, ledger.balance(account.ledgerAccountId())))
        .toList();
  }

  /**
   * Returns one of a customer's accounts with its balance.
   *
   * @param customerRef the customer
   * @param accountId the account
   * @return the account
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_found} if it does not
   *     exist or another customer holds it; {@code ledger_unavailable}
   */
  public AccountWithBalance accountOf(UUID customerRef, UUID accountId) {
    Account account =
        accounts
            .find(accountId)
            .filter(found -> found.customerRef().equals(customerRef))
            .orElseThrow(() -> AccountFailures.notFound(accountId));
    return new AccountWithBalance(account, ledger.balance(account.ledgerAccountId()));
  }

  /**
   * Returns any account, for other services.
   *
   * @param accountId the account
   * @return the account
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_found}
   */
  public Account account(UUID accountId) {
    return accounts.find(accountId).orElseThrow(() -> AccountFailures.notFound(accountId));
  }

  /**
   * Finds any account by its number, for other services such as the rail that delivers incoming
   * payments.
   *
   * @param identifier the IBAN or CLABE, in any grouping or case
   * @return the account
   * @throws dev.alinedbank.platform.error.DomainException {@code account_not_found}
   */
  public Account accountByNumber(String identifier) {
    String electronic = identifier.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
    return accounts
        .findByIdentifier(electronic)
        .orElseThrow(() -> AccountFailures.notFoundByNumber(electronic));
  }

  /**
   * An account with its balances.
   *
   * @param account the account
   * @param balance its balances, from the ledger
   */
  public record AccountWithBalance(Account account, LedgerBalance balance) {}
}
