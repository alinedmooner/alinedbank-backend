package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.OutgoingPayment;
import dev.alinedbank.payment.domain.PaymentRecord;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Where payments, their statuses and their authorisations are kept. Nothing is ever changed. */
public interface PaymentStore {

  /**
   * Reads a payment with where it stands.
   *
   * @param id the payment
   * @return it, or empty
   */
  Optional<PaymentRecord> find(UUID id);

  /**
   * Keeps a new payment waiting for authorisation, unless one with its id exists.
   *
   * @param order the order
   * @param binding the one-time code's binding
   * @param expiresAt when the code expires
   * @param maxAttempts the wrong codes allowed
   * @return {@code true} if kept
   */
  boolean create(OutgoingPayment order, String binding, Instant expiresAt, int maxAttempts);

  /**
   * Serialises the changes of one payment until the current transaction ends.
   *
   * @param id the payment
   */
  void lock(UUID id);

  /**
   * Records an attempt at the one-time code.
   *
   * @param id the payment
   * @param attemptNo its number, from 1
   * @param succeeded whether the code was right
   * @param at when
   */
  void recordAttempt(UUID id, int attemptNo, boolean succeeded, Instant at);

  /**
   * Records a status, unless another change took that number first.
   *
   * @param id the payment
   * @param changeNo the change's number
   * @param status the status reached
   * @param reason why, for rejections and cancellations
   * @param at when
   * @return {@code true} if recorded
   */
  boolean changeStatus(UUID id, int changeNo, String status, @Nullable String reason, Instant at);
}
