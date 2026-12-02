package dev.alinedbank.payment.application;

import java.time.Duration;

/**
 * How strong customer authentication of a payment works.
 *
 * @param codeLifetime how long a one-time code is accepted
 * @param maxAttempts the wrong codes allowed before the payment is cancelled
 * @param holdMargin how long the ledger keeps the funds held after the code expires, in case the
 *     cancellation does not reach it
 */
public record AuthorisationPolicy(Duration codeLifetime, int maxAttempts, Duration holdMargin) {}
