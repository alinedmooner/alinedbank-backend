package dev.alinedbank.ledger.domain;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.util.Locale;
import java.util.UUID;

/**
 * The business failures of the ledger, with the stable codes other services branch on.
 *
 * <ul>
 *   <li>{@code invalid_posting}: an entry with a non-positive amount, an amount in another currency
 *       than its account, or a transaction without entries.
 *   <li>{@code unbalanced_transaction}: debits and credits differ in some currency.
 *   <li>{@code insufficient_funds}: a customer's available balance would go negative.
 *   <li>{@code account_not_open}: an account that is blocked or closed was posted to.
 *   <li>{@code reversal_of_reversal}: a reversal cannot itself be reversed.
 * </ul>
 */
public final class LedgerFailures {

  /** Not instantiable. */
  private LedgerFailures() {}

  /**
   * An entry or transaction that is not a proper posting.
   *
   * @param reason what is wrong
   * @return the failure
   */
  public static DomainException invalidPosting(String reason) {
    return new DomainException(ErrorCategory.UNPROCESSABLE, "invalid_posting", reason);
  }

  /**
   * A transaction whose debits and credits differ in a currency.
   *
   * @param currencyCode the currency
   * @return the failure
   */
  public static DomainException unbalanced(String currencyCode) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "unbalanced_transaction",
        "Debits and credits differ in " + currencyCode,
        currencyCode);
  }

  /**
   * A customer's available balance would go negative.
   *
   * @param accountId the account
   * @return the failure
   */
  public static DomainException insufficientFunds(UUID accountId) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "insufficient_funds",
        "The account does not have enough available funds",
        accountId);
  }

  /**
   * A posting to an account that does not accept postings.
   *
   * @param accountId the account
   * @param status its status
   * @return the failure
   */
  public static DomainException accountNotOpen(UUID accountId, AccountStatus status) {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "account_not_open",
        "The account is " + status.name().toLowerCase(Locale.ROOT),
        accountId);
  }

  /**
   * An attempt to reverse a reversal.
   *
   * @param transactionId the reversal
   * @return the failure
   */
  public static DomainException reversalOfReversal(UUID transactionId) {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "reversal_of_reversal",
        "A reversal cannot be reversed; post a new transaction instead",
        transactionId);
  }
}
