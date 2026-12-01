package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.application.ChartOfAccounts;
import dev.alinedbank.ledger.domain.LedgerAccount;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The chart of accounts: the bank's own accounts per currency. */
@RestController
class SystemAccountsController {

  /** The use case. */
  private final ChartOfAccounts chart;

  /**
   * Creates the controller.
   *
   * @param chart the use case
   */
  SystemAccountsController(ChartOfAccounts chart) {
    this.chart = chart;
  }

  /**
   * Lists the system accounts of a currency.
   *
   * @param currency an ISO 4217 code
   * @return the accounts
   */
  @GetMapping("/internal/v1/system-accounts")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  SystemAccountsView systemAccounts(@RequestParam @Pattern(regexp = "[A-Z]{3}") String currency) {
    return new SystemAccountsView(
        chart.systemAccounts(currency).stream().map(SystemAccountView::from).toList());
  }

  /**
   * The list of system accounts.
   *
   * @param items the accounts
   */
  record SystemAccountsView(List<SystemAccountView> items) {}

  /**
   * One system account.
   *
   * @param id its identifier
   * @param code its code, for example {@code EUR.NOSTRO}
   * @param purpose what it is for
   * @param accountClass its class
   * @param normalSide the side that increases it
   * @param currency its currency
   * @param status whether it accepts postings
   */
  record SystemAccountView(
      UUID id,
      String code,
      String purpose,
      String accountClass,
      String normalSide,
      String currency,
      String status) {

    /**
     * Maps an account.
     *
     * @param account the account
     * @return its view
     */
    static SystemAccountView from(LedgerAccount account) {
      return new SystemAccountView(
          account.id(),
          account.code(),
          account.purpose(),
          account.accountClass().name(),
          account.accountClass().normalSide().name(),
          account.currency().getCurrencyCode(),
          account.status().name());
    }
  }
}
