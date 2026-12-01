package dev.alinedbank.account.accounts;

import dev.alinedbank.account.accounts.AccountQueries.AccountWithBalance;
import dev.alinedbank.platform.money.Money;
import dev.alinedbank.platform.security.CurrentPrincipal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The customer's accounts, as the front-end's contract describes them ({@code GET /accounts} and
 * {@code GET /accounts/{accountId}}). Only customers may call it, and only their own accounts exist
 * for them.
 */
@RestController
@RequestMapping("/api/v1/accounts")
class CustomerAccountsController {

  /** Reads accounts. */
  private final AccountQueries queries;

  /**
   * Creates the controller.
   *
   * @param queries reads accounts
   */
  CustomerAccountsController(AccountQueries queries) {
    this.queries = queries;
  }

  /**
   * Lists the caller's accounts with their balances, and the totals per currency.
   *
   * @param caller the customer
   * @return the accounts and totals
   */
  @GetMapping
  AccountListView list(CurrentPrincipal caller) {
    List<AccountWithBalance> accounts = queries.accountsOf(customer(caller));
    Map<Currency, Money[]> totals = new LinkedHashMap<>();
    for (AccountWithBalance account : accounts) {
      Currency currency = account.account().product().currency();
      Money[] sums =
          totals.computeIfAbsent(
              currency, code -> new Money[] {Money.zero(code), Money.zero(code)});
      sums[0] = sums[0].plus(account.balance().ledger());
      sums[1] = sums[1].plus(account.balance().available());
    }
    List<CurrencyTotalView> totalViews = new ArrayList<>();
    totals.forEach((currency, sums) ->
        totalViews.add(
            new CurrencyTotalView(
                currency.getCurrencyCode(), MoneyView.of(sums[0]), MoneyView.of(sums[1]))));
    return new AccountListView(accounts.stream().map(AccountSummaryView::of).toList(), totalViews);
  }

  /**
   * Reads one of the caller's accounts.
   *
   * @param caller the customer
   * @param accountId the account
   * @return the account with its product details
   */
  @GetMapping("/{accountId}")
  AccountDetailsView get(CurrentPrincipal caller, @PathVariable UUID accountId) {
    return AccountDetailsView.of(queries.accountOf(customer(caller), accountId));
  }

  /**
   * Reads the caller's customer identifier.
   *
   * @param caller the caller
   * @return the customer
   * @throws dev.alinedbank.platform.error.DomainException {@code customer_required} for a service
   */
  private static UUID customer(CurrentPrincipal caller) {
    return UUID.fromString(caller.requireCustomerId());
  }

  /**
   * The list of accounts.
   *
   * @param items the accounts
   * @param totals one total per currency held
   */
  record AccountListView(List<AccountSummaryView> items, List<CurrencyTotalView> totals) {}

  /**
   * The sum of the balances of the customer's accounts in one currency.
   *
   * @param currency the currency
   * @param ledger the sum of ledger balances
   * @param available the sum of available balances
   */
  record CurrencyTotalView(String currency, MoneyView ledger, MoneyView available) {}

  /**
   * An account's two balances.
   *
   * @param ledger the sum of booked entries
   * @param available what can be spent now
   */
  record BalancesView(MoneyView ledger, MoneyView available) {}

  /**
   * An account in a list.
   *
   * @param id its identifier
   * @param type {@code CURRENT} or {@code SAVINGS}
   * @param name its nickname, or the product's name
   * @param currency its currency
   * @param identifier its IBAN or CLABE
   * @param status {@code ACTIVE}, {@code BLOCKED} or {@code CLOSED}
   * @param balances its balances
   */
  record AccountSummaryView(
      UUID id,
      String type,
      String name,
      String currency,
      IdentifierView identifier,
      String status,
      BalancesView balances) {

    /**
     * Maps an account.
     *
     * @param found the account with its balances
     * @return its view
     */
    static AccountSummaryView of(AccountWithBalance found) {
      Account account = found.account();
      return new AccountSummaryView(
          account.id(),
          account.product().type(),
          account.displayName(),
          account.product().currency().getCurrencyCode(),
          IdentifierView.of(account),
          account.status(),
          new BalancesView(
              MoneyView.of(found.balance().ledger()), MoneyView.of(found.balance().available())));
    }
  }

  /**
   * An account with its product details.
   *
   * @param id its identifier
   * @param type {@code CURRENT} or {@code SAVINGS}
   * @param name its nickname, or the product's name
   * @param currency its currency
   * @param identifier its IBAN or CLABE
   * @param status {@code ACTIVE}, {@code BLOCKED} or {@code CLOSED}
   * @param balances its balances
   * @param productName the product's name
   * @param openedOn the day it was opened
   * @param overdraftLimit how far below zero it may go
   */
  record AccountDetailsView(
      UUID id,
      String type,
      String name,
      String currency,
      IdentifierView identifier,
      String status,
      BalancesView balances,
      String productName,
      LocalDate openedOn,
      MoneyView overdraftLimit) {

    /**
     * Maps an account.
     *
     * @param found the account with its balances
     * @return its view
     */
    static AccountDetailsView of(AccountWithBalance found) {
      AccountSummaryView summary = AccountSummaryView.of(found);
      return new AccountDetailsView(
          summary.id(),
          summary.type(),
          summary.name(),
          summary.currency(),
          summary.identifier(),
          summary.status(),
          summary.balances(),
          found.account().product().displayName(),
          found.account().openedOn(),
          MoneyView.of(found.balance().overdraftLimit()));
    }
  }
}
