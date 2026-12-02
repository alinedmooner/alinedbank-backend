package dev.alinedbank.payment.domain;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * A payment with where it stands: its latest status and its authorisation.
 *
 * @param order the order, as given
 * @param status the latest status
 * @param changeNo the number of that status change; the next one is {@code changeNo + 1}
 * @param reason why it was rejected or cancelled, if it was
 * @param settledAt when it settled, if it did
 * @param authorisation the one-time code it waits for
 */
public record PaymentRecord(
    OutgoingPayment order,
    String status,
    int changeNo,
    @Nullable String reason,
    @Nullable Instant settledAt,
    Authorisation authorisation) {

  /** Waiting for the customer's one-time code. */
  public static final String PENDING_AUTHORISATION = "PENDING_AUTHORISATION";

  /** Authorised; the funds are being moved. */
  public static final String VALIDATED = "VALIDATED";

  /** The money reached the payee. */
  public static final String SETTLED = "SETTLED";

  /** Refused after authorisation; the funds were released. */
  public static final String REJECTED = "REJECTED";

  /** Not authorised in time or in three attempts; the funds were released. */
  public static final String CANCELLED = "CANCELLED";

  /**
   * Returns the codes the customer may still get wrong.
   *
   * @return the attempts left, never negative
   */
  public int attemptsLeft() {
    return Math.max(0, authorisation.maxAttempts() - authorisation.failedAttempts());
  }

  /**
   * The one-time code a payment waits for, and the attempts at it.
   *
   * @param binding the code's binding to the payment, amount and payee
   * @param expiresAt when the code stops being accepted
   * @param maxAttempts the wrong codes allowed
   * @param attempts every attempt so far
   * @param failedAttempts the wrong ones
   */
  public record Authorisation(
      String binding, Instant expiresAt, int maxAttempts, int attempts, int failedAttempts) {}
}
