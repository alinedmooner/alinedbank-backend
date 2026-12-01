package dev.alinedbank.account.accounts;

import dev.alinedbank.account.ledger.Ledger;
import dev.alinedbank.platform.money.AccountIdentifierKind;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Opens accounts. The account's identifier is derived from the caller's Idempotency-Key and the
 * customer, so a retry after any failure reaches the same ledger account (the ledger opens one per
 * owner) and stores the same account, never a second one.
 *
 * <p>The ledger is called before the account is stored and outside any database transaction, so no
 * connection is held while it answers. If storing fails after the ledger opened its account, the
 * retry finds that ledger account again.
 */
@Service
public class AccountOpening {

  /** Status of a newly opened account. */
  private static final String ACTIVE = "ACTIVE";

  /** Accounts and products. */
  private final AccountRepository accounts;

  /** The ledger. */
  private final Ledger ledger;

  /** The bank's codes per market. */
  private final NumberingProperties numbering;

  /** The source of the opening date. */
  private final Clock clock;

  /**
   * Creates the service.
   *
   * @param accounts accounts and products
   * @param ledger the ledger
   * @param numbering the bank's codes per market
   * @param clock the source of the opening date
   */
  AccountOpening(
      AccountRepository accounts, Ledger ledger, NumberingProperties numbering, Clock clock) {
    this.accounts = accounts;
    this.ledger = ledger;
    this.numbering = numbering;
    this.clock = clock;
  }

  /**
   * Opens an account for a customer.
   *
   * @param customerRef the customer
   * @param productCode the product
   * @param idempotencyKey the caller's key for this opening
   * @return the account
   * @throws dev.alinedbank.platform.error.DomainException {@code unknown_product}, or {@code
   *     ledger_unavailable} if the ledger does not answer
   */
  public Account open(UUID customerRef, String productCode, UUID idempotencyKey) {
    Product product =
        accounts
            .product(productCode)
            .orElseThrow(() -> AccountFailures.unknownProduct(productCode));
    UUID id =
        UUID.nameUUIDFromBytes(
            ("account:" + customerRef + ":" + idempotencyKey).getBytes(StandardCharsets.UTF_8));
    Optional<Account> existing = accounts.find(id);
    if (existing.isPresent()) {
      return existing.get();
    }
    UUID ledgerAccountId = ledger.openAccount(id, product.currency());
    long number = accounts.nextAccountNumber();
    String identifier =
        product.identifierKind() == AccountIdentifierKind.IBAN
            ? AccountNumbers.spanishIban(
                    numbering.es().bankCode(), numbering.es().branchCode(), number)
                .value()
            : AccountNumbers.clabe(numbering.mx().bankCode(), numbering.mx().plazaCode(), number)
                .value();
    Account account =
        new Account(
            id,
            customerRef,
            product,
            identifier,
            null,
            ACTIVE,
            ledgerAccountId,
            LocalDate.now(clock));
    accounts.insert(account);
    return account;
  }
}
