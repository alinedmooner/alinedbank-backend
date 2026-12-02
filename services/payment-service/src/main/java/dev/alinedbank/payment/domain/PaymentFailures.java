package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.error.FieldViolation;
import java.util.List;

/** The failures of beneficiaries and outgoing payments, with the codes the front-end reads. */
public final class PaymentFailures {

  /** Not instantiable. */
  private PaymentFailures() {}

  /**
   * The customer already saved that account.
   *
   * @return the failure (409)
   */
  public static DomainException beneficiaryExists() {
    return new DomainException(
        ErrorCategory.CONFLICT, "beneficiary_exists", "That account is already saved");
  }

  /**
   * No such beneficiary of the customer.
   *
   * @return the failure (404)
   */
  public static DomainException beneficiaryNotFound() {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "beneficiary_not_found", "There is no such beneficiary");
  }

  /**
   * No such payment of the customer.
   *
   * @return the failure (404)
   */
  public static DomainException paymentNotFound() {
    return new DomainException(
        ErrorCategory.NOT_FOUND, "payment_not_found", "There is no such payment");
  }

  /**
   * A rail the bank does not offer.
   *
   * @return the failure (422)
   */
  public static DomainException unsupportedRail() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE, "unsupported_rail", "The bank does not offer that rail");
  }

  /**
   * The account to pay from is not one of the customer's.
   *
   * @return the failure (422)
   */
  public static DomainException debtorAccountNotFound() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "debtor_account_not_found",
        "Choose one of your accounts to pay from");
  }

  /**
   * The amount is not in the accounts' currency.
   *
   * @return the failure (422)
   */
  public static DomainException currencyMismatch() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "currency_mismatch",
        "The amount must be in the currency of both accounts");
  }

  /**
   * The payee is at another bank, which the bank does not pay.
   *
   * @return the failure (422)
   */
  public static DomainException externalTransfersUnavailable() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "external_transfers_unavailable",
        "For now you can only pay accounts at AlinedBank");
  }

  /**
   * Paying an account from itself.
   *
   * @return the failure (422)
   */
  public static DomainException sameAccount() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE, "same_account", "Choose a different account to pay");
  }

  /**
   * The payee's account is closed.
   *
   * @return the failure (422)
   */
  public static DomainException creditorAccountClosed() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "creditor_account_closed",
        "The payee's account cannot receive payments");
  }

  /**
   * The Idempotency-Key was used for another order.
   *
   * @return the failure (422)
   */
  public static DomainException idempotencyKeyReused() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "idempotency_key_reused",
        "That Idempotency-Key was used for another payment");
  }

  /**
   * The payment no longer waits for authorisation.
   *
   * @return the failure (409)
   */
  public static DomainException notPending() {
    return new DomainException(
        ErrorCategory.CONFLICT, "payment_not_pending", "The payment no longer waits for you");
  }

  /**
   * A method of authentication the bank does not offer yet.
   *
   * @return the failure (422)
   */
  public static DomainException methodUnavailable() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "authorisation_method_unavailable",
        "Confirm the payment with the code we sent you");
  }

  /**
   * A wrong code, with attempts left. The field error says how many, as the answer is not a payment
   * the customer could read them from.
   *
   * @param attemptsLeft the wrong codes still allowed
   * @return the failure (422), pointing at the code
   */
  public static DomainException invalidCode(int attemptsLeft) {
    String left =
        "That code is not right. %d %s left."
            .formatted(attemptsLeft, attemptsLeft == 1 ? "attempt" : "attempts");
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "invalid_otp",
        left,
        List.of(new FieldViolation("otp", "invalid_otp", left)));
  }
}
