package dev.alinedbank.payment.application;

import dev.alinedbank.platform.money.Money;
import java.util.UUID;

/** Sends a customer the one-time code that confirms a payment. */
@FunctionalInterface
public interface OneTimeCodeSender {

  /**
   * Sends the code with what it confirms. A failure is logged, not thrown: the payment waits, and
   * expires if the code never arrives.
   *
   * @param customer the customer
   * @param code the code
   * @param amount the amount it confirms
   * @param payeeName the payee it confirms
   */
  void send(UUID customer, String code, Money amount, String payeeName);
}
