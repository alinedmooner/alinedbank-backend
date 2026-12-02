package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.Receipt;
import dev.alinedbank.payment.domain.Scheme;
import java.util.Optional;

/** Where receipts are kept, one per rail message, never changed. */
public interface InboundTransferStore {

  /**
   * Finds the receipt of a message.
   *
   * @param scheme the rail
   * @param messageId the message
   * @return its receipt, or empty if it was never decided
   */
  Optional<Receipt> find(Scheme scheme, String messageId);

  /**
   * Keeps a receipt, unless the message already has one.
   *
   * @param receipt the receipt
   * @return {@code true} if kept; {@code false} if the message already had a receipt
   */
  boolean save(Receipt receipt);
}
