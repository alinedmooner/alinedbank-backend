package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.idempotency.Idempotent;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Accounts for other services: opening one for a customer (scope {@code accounts:open}, with an
 * {@code Idempotency-Key}) and reading one with its ledger account (scope {@code accounts:read}).
 */
@RestController
@RequestMapping("/internal/v1/accounts")
class InternalAccountsController {

  /** Opens accounts. */
  private final AccountOpening opening;

  /** Reads them. */
  private final AccountQueries queries;

  /**
   * Creates the controller.
   *
   * @param opening opens accounts
   * @param queries reads them
   */
  InternalAccountsController(AccountOpening opening, AccountQueries queries) {
    this.opening = opening;
    this.queries = queries;
  }

  /**
   * Opens an account. A repeat with the same Idempotency-Key gets the first response.
   *
   * @param idempotencyKey the caller's key for this opening
   * @param request the customer and the product
   * @return 201 with the account and its location
   */
  @PostMapping
  @Idempotent
  @PreAuthorize("hasAuthority('SCOPE_accounts:open')")
  ResponseEntity<InternalAccountView> open(
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody OpenAccountRequest request) {
    Account account = opening.open(request.customerId(), request.productCode(), idempotencyKey);
    return ResponseEntity.created(URI.create("/internal/v1/accounts/" + account.id()))
        .body(InternalAccountView.of(account));
  }

  /**
   * Reads an account.
   *
   * @param id its identifier
   * @return the account with its customer and ledger account
   */
  @GetMapping("/{id}")
  @PreAuthorize("hasAuthority('SCOPE_accounts:read')")
  InternalAccountView get(@PathVariable UUID id) {
    return InternalAccountView.of(queries.account(id));
  }

  /**
   * Finds an account by its number.
   *
   * @param identifier the IBAN or CLABE, in any grouping or case
   * @return the account with its customer and ledger account
   */
  @GetMapping(params = "identifier")
  @PreAuthorize("hasAuthority('SCOPE_accounts:read')")
  InternalAccountView byNumber(@RequestParam String identifier) {
    return InternalAccountView.of(queries.accountByNumber(identifier));
  }

  /**
   * An account to open.
   *
   * @param customerId the customer who will hold it
   * @param productCode the product, for example {@code ES_CURRENT}
   */
  record OpenAccountRequest(@NotNull UUID customerId, @NotBlank String productCode) {}

  /**
   * An account as other services see it.
   *
   * @param id its identifier
   * @param customerId the customer who holds it
   * @param productCode its product
   * @param type {@code CURRENT} or {@code SAVINGS}
   * @param currency its currency
   * @param identifier its IBAN or CLABE
   * @param status {@code ACTIVE}, {@code BLOCKED} or {@code CLOSED}
   * @param ledgerAccountId the ledger account that holds its money, for posting to it
   * @param openedOn the day it was opened
   */
  record InternalAccountView(
      UUID id,
      UUID customerId,
      String productCode,
      String type,
      String currency,
      IdentifierView identifier,
      String status,
      UUID ledgerAccountId,
      LocalDate openedOn) {

    /**
     * Maps an account.
     *
     * @param account the account
     * @return its view
     */
    static InternalAccountView of(Account account) {
      return new InternalAccountView(
          account.id(),
          account.customerRef(),
          account.product().code(),
          account.product().type(),
          account.product().currency().getCurrencyCode(),
          IdentifierView.of(account),
          account.status(),
          account.ledgerAccountId(),
          account.openedOn());
    }
  }
}
