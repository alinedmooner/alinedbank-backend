package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.util.UUID;

/**
 * The failures of accounts, with stable codes: {@code unknown_product} and {@code
 * account_not_found}. An account another customer holds is {@code account_not_found} too, so its
 * existence is never revealed.
 */
final class AccountFailures {

  /** Not instantiable. */
  private AccountFailures() {}

  /**
   * A product that does not exist.
   *
   * @param code the product code
   * @return the failure
   */
  static DomainException unknownProduct(String code) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE, "unknown_product", "There is no such product", code);
  }

  /**
   * An account number that belongs to no account.
   *
   * @param identifier the IBAN or CLABE
   * @return the failure
   */
  static DomainException notFoundByNumber(String identifier) {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "account_not_found", "There is no such account", identifier);
  }

  /**
   * An account that does not exist, or not for this caller.
   *
   * @param accountId the account
   * @return the failure
   */
  static DomainException notFound(UUID accountId) {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "account_not_found", "There is no such account", accountId);
  }
}
