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
 *   <li>{@code idempotency_key_reused}: a key already recorded another movement.
 *   <li>{@code account_not_found}: an account the ledger does not have, named by a posting (422) or
 *       asked for (404).
 *   <li>{@code owner_has_account}: the owner already has a ledger account in another currency.
 *   <li>{@code unsupported_currency}: the bank does not operate in the currency.
 *   <li>{@code already_reversed}: the transaction was reversed by another request.
 *   <li>{@code unknown_transaction_type}: a posting names a type the ledger does not have.
 *   <li>{@code transaction_not_found}: no transaction has the identifier asked for.
 *   <li>{@code hold_not_found}: no hold has the identifier asked for.
 *   <li>{@code hold_not_active}: the hold was already captured, released or expired.
 *   <li>{@code capture_exceeds_hold}: a capture asks for more than the hold reserved.
 *   <li>{@code ledger_busy}: the accounts stayed locked by other postings for too long; retrying
 *       with the same key is safe.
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
   * A key that already recorded a different movement.
   *
   * @param idempotencyKey the key
   * @return the failure
   */
  public static DomainException idempotencyKeyReused(String idempotencyKey) {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "idempotency_key_reused",
        "The idempotency key already recorded a different transaction",
        idempotencyKey);
  }

  /**
   * A posting to an account the ledger does not have.
   *
   * @param accountId the account
   * @return the failure
   */
  public static DomainException accountNotFound(UUID accountId) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "account_not_found",
        "The ledger has no such account",
        accountId);
  }

  /**
   * An account asked for that does not exist.
   *
   * @param accountId the account
   * @return the failure
   */
  public static DomainException noSuchAccount(UUID accountId) {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "account_not_found", "The ledger has no such account", accountId);
  }

  /**
   * An owner that already has a ledger account, in another currency.
   *
   * @param ownerRef the owner
   * @return the failure
   */
  public static DomainException ownerHasAccount(UUID ownerRef) {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "owner_has_account",
        "The owner already has a ledger account in another currency",
        ownerRef);
  }

  /**
   * A currency the bank does not operate in.
   *
   * @param currencyCode the currency
   * @return the failure
   */
  public static DomainException unsupportedCurrency(String currencyCode) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "unsupported_currency",
        "The bank does not operate in this currency",
        currencyCode);
  }

  /**
   * A transaction another request already reversed.
   *
   * @param transactionId the transaction
   * @return the failure
   */
  public static DomainException alreadyReversed(UUID transactionId) {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "already_reversed",
        "The transaction was already reversed",
        transactionId);
  }

  /**
   * A posting with a type the ledger does not have.
   *
   * @param type the type
   * @return the failure
   */
  public static DomainException unknownTransactionType(String type) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "unknown_transaction_type",
        "The ledger has no such transaction type",
        type);
  }

  /**
   * A transaction that does not exist.
   *
   * @param transactionId its identifier
   * @return the failure
   */
  public static DomainException transactionNotFound(UUID transactionId) {
    return new DomainException(
        ErrorCategory.NOT_FOUND,
        "transaction_not_found",
        "The ledger has no such transaction",
        transactionId);
  }

  /**
   * A hold that does not exist.
   *
   * @param holdId its identifier
   * @return the failure
   */
  public static DomainException holdNotFound(UUID holdId) {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "hold_not_found", "The ledger has no such hold", holdId);
  }

  /**
   * A hold that already ended.
   *
   * @param holdId its identifier
   * @param status how it ended
   * @return the failure
   */
  public static DomainException holdNotActive(UUID holdId, HoldStatus status) {
    return new DomainException(
        ErrorCategory.CONFLICT,
        "hold_not_active",
        "The hold is " + status.name().toLowerCase(Locale.ROOT),
        holdId);
  }

  /**
   * A capture larger than its hold.
   *
   * @param holdId the hold
   * @return the failure
   */
  public static DomainException captureExceedsHold(UUID holdId) {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "capture_exceeds_hold",
        "A capture cannot exceed the held amount",
        holdId);
  }

  /**
   * Accounts that stayed locked by other postings for longer than the lock timeout.
   *
   * @return the failure
   */
  public static DomainException busy() {
    return new DomainException(
        ErrorCategory.UNAVAILABLE,
        "ledger_busy",
        "The accounts are busy; retry with the same idempotency key");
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
