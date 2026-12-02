package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.InboundDecision;
import dev.alinedbank.payment.domain.InboundTransfer;
import dev.alinedbank.payment.domain.Receipt;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Receives credit transfers from a rail. Each message is decided once: a repeat, which rails send
 * whenever they doubt an answer arrived, gets the first receipt.
 *
 * <p>The ledger is called before the receipt is kept, and its key is derived from the message, so a
 * retry after any failure credits the account once. If the ledger or account-service does not
 * answer, nothing is kept and the rail's retry decides again.
 */
@Service
public class InboundTransfers {

  /** Receipts. */
  private final InboundTransferStore receipts;

  /** account-service. */
  private final AccountDirectory accounts;

  /** The ledger. */
  private final LedgerPostings ledger;

  /** The source of the decision instant. */
  private final Clock clock;

  /**
   * Creates the use case.
   *
   * @param receipts receipts
   * @param accounts account-service
   * @param ledger the ledger
   * @param clock the source of the decision instant
   */
  InboundTransfers(
      InboundTransferStore receipts,
      AccountDirectory accounts,
      LedgerPostings ledger,
      Clock clock) {
    this.receipts = receipts;
    this.accounts = accounts;
    this.ledger = ledger;
    this.clock = clock;
  }

  /**
   * Decides an incoming transfer, or returns how it was decided before.
   *
   * @param transfer the transfer
   * @return the receipt: credited or rejected with a reason
   * @throws dev.alinedbank.platform.error.DomainException {@code accounts_unavailable} or {@code
   *     ledger_unavailable}; nothing is kept then
   */
  public Receipt receive(InboundTransfer transfer) {
    Optional<Receipt> earlier = receipts.find(transfer.scheme(), transfer.messageId());
    if (earlier.isPresent()) {
      return earlier.get();
    }
    Optional<CreditedAccount> account = accounts.findByNumber(transfer.creditorIdentifier());
    Optional<String> rejection = InboundDecision.reasonToReject(transfer, account.orElse(null));
    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    Receipt receipt;
    if (rejection.isPresent() || account.isEmpty()) {
      receipt = Receipt.rejected(transfer, now, rejection.orElse("AC01"));
    } else {
      UUID transaction =
          ledger.deposit(
              "rail:"
                  + transfer.scheme().name().toLowerCase(Locale.ROOT)
                  + ":"
                  + transfer.messageId(),
              transfer.scheme().currency(),
              account.get().ledgerAccountId(),
              transfer.amount(),
              transfer.messageId());
      receipt = Receipt.credited(transfer, now, account.get().accountId(), transaction);
    }
    if (receipts.save(receipt)) {
      return receipt;
    }
    return receipts
        .find(transfer.scheme(), transfer.messageId())
        .orElseThrow(() -> new IllegalStateException("A decided message has no receipt"));
  }
}
