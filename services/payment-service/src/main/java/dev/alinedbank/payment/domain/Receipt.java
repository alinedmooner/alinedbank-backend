package dev.alinedbank.payment.domain;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What the bank decided about an incoming transfer: credited, with the account and the ledger
 * transaction, or rejected, with the reason. Kept once per message, so a repeat gets the same.
 *
 * @param transfer the transfer
 * @param receivedAt when it was decided
 * @param accepted whether it was credited
 * @param reasonCode the ISO 20022 reason of a rejection
 * @param accountId the credited account
 * @param ledgerTransactionId the ledger transaction that credited it
 */
public record Receipt(
    InboundTransfer transfer,
    Instant receivedAt,
    boolean accepted,
    @Nullable String reasonCode,
    @Nullable UUID accountId,
    @Nullable UUID ledgerTransactionId) {

  /**
   * Checks that the receipt matches its outcome.
   *
   * @param transfer the transfer
   * @param receivedAt when it was decided
   * @param accepted whether it was credited
   * @param reasonCode the reason of a rejection
   * @param accountId the credited account
   * @param ledgerTransactionId the crediting transaction
   * @throws IllegalArgumentException for a credit without account or transaction, or a rejection
   *     without reason
   */
  public Receipt {
    if (accepted != (accountId != null && ledgerTransactionId != null && reasonCode == null)) {
      throw new IllegalArgumentException("A receipt is a credit or a rejection with its reason");
    }
    if (!accepted && (reasonCode == null || accountId != null || ledgerTransactionId != null)) {
      throw new IllegalArgumentException("A rejection has a reason and credits nothing");
    }
  }

  /**
   * A credit.
   *
   * @param transfer the transfer
   * @param at when it was decided
   * @param accountId the credited account
   * @param ledgerTransactionId the crediting transaction
   * @return the receipt
   */
  public static Receipt credited(
      InboundTransfer transfer, Instant at, UUID accountId, UUID ledgerTransactionId) {
    return new Receipt(transfer, at, true, null, accountId, ledgerTransactionId);
  }

  /**
   * A rejection.
   *
   * @param transfer the transfer
   * @param at when it was decided
   * @param reasonCode the ISO 20022 reason
   * @return the receipt
   */
  public static Receipt rejected(InboundTransfer transfer, Instant at, String reasonCode) {
    return new Receipt(transfer, at, false, reasonCode, null, null);
  }
}
