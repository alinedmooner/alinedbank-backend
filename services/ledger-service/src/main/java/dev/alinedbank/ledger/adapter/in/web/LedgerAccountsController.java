package dev.alinedbank.ledger.adapter.in.web;

import dev.alinedbank.ledger.application.AccountEntry;
import dev.alinedbank.ledger.application.CustomerAccounts;
import dev.alinedbank.ledger.application.CustomerAccounts.OpenResult;
import dev.alinedbank.ledger.application.EntryPosition;
import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import dev.alinedbank.platform.web.pagination.Cursor;
import dev.alinedbank.platform.web.pagination.CursorPage;
import dev.alinedbank.platform.web.pagination.PageQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ledger accounts over the internal API: account-service opens customer accounts; any service with
 * {@code ledger:read} reads an account, its balance and its history.
 */
@RestController
@RequestMapping("/internal/v1/accounts")
class LedgerAccountsController {

  /** The use cases. */
  private final CustomerAccounts accounts;

  /**
   * Creates the controller.
   *
   * @param accounts the use cases
   */
  LedgerAccountsController(CustomerAccounts accounts) {
    this.accounts = accounts;
  }

  /**
   * Opens the ledger account of a customer account.
   *
   * @param request the owner and the currency
   * @return 201 with its location when opened now; 200 when the owner already had it
   */
  @PostMapping
  @PreAuthorize("hasAuthority('SCOPE_ledger:accounts')")
  ResponseEntity<AccountView> open(@Valid @RequestBody OpenAccountRequest request) {
    OpenResult result = accounts.open(request.ownerRef(), request.currency());
    AccountView view = AccountView.from(result.account());
    if (result.replayed()) {
      return ResponseEntity.ok(view);
    }
    return ResponseEntity.created(URI.create("/internal/v1/accounts/" + view.id())).body(view);
  }

  /**
   * Reads an account.
   *
   * @param id its identifier
   * @return the account
   */
  @GetMapping("/{id}")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  AccountView get(@PathVariable UUID id) {
    return AccountView.from(accounts.account(id));
  }

  /**
   * Reads an account's balance.
   *
   * @param id the account
   * @return its balances
   */
  @GetMapping("/{id}/balance")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  BalanceView balance(@PathVariable UUID id) {
    return BalanceView.from(accounts.balance(id));
  }

  /**
   * Lists an account's entries, newest first.
   *
   * @param id the account
   * @param page the cursor and the page size
   * @return a page of entries
   */
  @GetMapping("/{id}/entries")
  @PreAuthorize("hasAuthority('SCOPE_ledger:read')")
  CursorPage<AccountEntryView> entries(@PathVariable UUID id, PageQuery page) {
    Cursor cursor = page.cursor();
    List<AccountEntryView> rows =
        accounts.entries(id, cursor == null ? null : position(cursor), page.rowsToFetch()).stream()
            .map(AccountEntryView::from)
            .toList();
    return CursorPage.of(
        rows,
        page.limit(),
        entry -> List.of(entry.transactionId().toString(), String.valueOf(entry.lineNumber())));
  }

  /**
   * Reads a position from a cursor.
   *
   * @param cursor the cursor
   * @return the entry it points after
   * @throws DomainException {@code invalid_cursor} if it was not made by this endpoint
   */
  private static EntryPosition position(Cursor cursor) {
    try {
      List<String> parts = cursor.parts();
      if (parts.size() != 2) {
        throw new IllegalArgumentException("Two parts expected");
      }
      return new EntryPosition(UUID.fromString(parts.get(0)), Integer.parseInt(parts.get(1)));
    } catch (IllegalArgumentException malformed) {
      throw new DomainException(
          ErrorCategory.BAD_REQUEST, "invalid_cursor", "The cursor is not valid for this list");
    }
  }

  /**
   * A customer ledger account to open.
   *
   * @param ownerRef the account of account-service it backs
   * @param currency its ISO 4217 currency
   */
  record OpenAccountRequest(
      @NotNull UUID ownerRef, @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {}

  /**
   * A ledger account.
   *
   * @param id its identifier
   * @param code its code
   * @param purpose what it is for
   * @param accountClass its class
   * @param normalSide the side that increases it
   * @param currency its currency
   * @param ownerRef the account of account-service it backs, for a customer account
   * @param overdraftLimit how far below zero its available balance may go
   * @param status whether it accepts postings
   */
  record AccountView(
      UUID id,
      String code,
      String purpose,
      String accountClass,
      Side normalSide,
      String currency,
      @Nullable UUID ownerRef,
      MoneyView overdraftLimit,
      String status) {

    /**
     * Maps an account.
     *
     * @param account the account
     * @return its view
     */
    static AccountView from(LedgerAccount account) {
      return new AccountView(
          account.id(),
          account.code(),
          account.purpose(),
          account.accountClass().name(),
          account.accountClass().normalSide(),
          account.currency().getCurrencyCode(),
          account.ownerRef(),
          MoneyView.from(Money.of(account.overdraftLimitMinor(), account.currency())),
          account.status().name());
    }
  }

  /**
   * An account's balances.
   *
   * @param accountId the account
   * @param ledgerBalance the balance of its entries, positive on its normal side
   * @param held what its open holds reserve
   * @param overdraftLimit how far below zero its available balance may go
   * @param available what it can still spend: ledger balance - held + overdraft limit
   */
  record BalanceView(
      UUID accountId,
      MoneyView ledgerBalance,
      MoneyView held,
      MoneyView overdraftLimit,
      MoneyView available) {

    /**
     * Maps a balance.
     *
     * @param balance the balance
     * @return its view
     */
    static BalanceView from(AccountBalance balance) {
      LedgerAccount account = balance.account();
      return new BalanceView(
          account.id(),
          MoneyView.from(balance.ledgerBalance()),
          MoneyView.from(Money.of(balance.heldMinor(), account.currency())),
          MoneyView.from(Money.of(account.overdraftLimitMinor(), account.currency())),
          MoneyView.from(balance.available()));
    }
  }

  /**
   * One line of an account's history.
   *
   * @param transactionId the transaction
   * @param lineNumber the entry's position in it
   * @param type the transaction's type
   * @param effectiveAt when it takes effect
   * @param recordedAt when the journal recorded it
   * @param side {@code DEBIT} or {@code CREDIT}
   * @param amount the amount
   * @param externalRef the transaction's reference outside the ledger, if any
   */
  record AccountEntryView(
      UUID transactionId,
      int lineNumber,
      String type,
      Instant effectiveAt,
      Instant recordedAt,
      Side side,
      MoneyView amount,
      @Nullable String externalRef) {

    /**
     * Maps an entry.
     *
     * @param entry the entry
     * @return its view
     */
    static AccountEntryView from(AccountEntry entry) {
      return new AccountEntryView(
          entry.transactionId(),
          entry.lineNumber(),
          entry.type(),
          entry.effectiveAt(),
          entry.recordedAt(),
          entry.side(),
          MoneyView.from(entry.amount()),
          entry.externalRef());
    }
  }
}
