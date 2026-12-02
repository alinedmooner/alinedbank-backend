package dev.alinedbank.payment.adapter.in.web;

import dev.alinedbank.payment.application.InboundTransfers;
import dev.alinedbank.payment.domain.InboundTransfer;
import dev.alinedbank.payment.domain.Receipt;
import dev.alinedbank.payment.domain.Scheme;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Currency;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The rail's endpoint: credit transfers from SEPA or SPEI (the essentials of a pacs.008), answered
 * with a status report (the essentials of a pacs.002): {@code ACSC} when credited, {@code RJCT}
 * with an ISO 20022 reason otherwise. Only the rail may call it (scope {@code rail:inbound}).
 */
@RestController
class RailController {

  /** The use case. */
  private final InboundTransfers transfers;

  /**
   * Creates the controller.
   *
   * @param transfers the use case
   */
  RailController(InboundTransfers transfers) {
    this.transfers = transfers;
  }

  /**
   * Receives a credit transfer. A repeated message gets the first report.
   *
   * @param scheme {@code SEPA} or {@code SPEI}
   * @param message the transfer
   * @return the status report
   */
  @PostMapping("/internal/v1/rails/{scheme}/credit-transfers")
  @PreAuthorize("hasAuthority('SCOPE_rail:inbound')")
  StatusReport receive(@PathVariable Scheme scheme, @Valid @RequestBody CreditTransfer message) {
    Currency currency;
    try {
      currency = Currency.getInstance(message.amount().currency());
    } catch (IllegalArgumentException unknown) {
      throw new DomainException(
          ErrorCategory.UNPROCESSABLE, "validation_failed", "Unknown currency");
    }
    Receipt receipt =
        transfers.receive(
            new InboundTransfer(
                message.messageId(),
                scheme,
                message.creditor().identifier().replaceAll("\\s", ""),
                Money.of(message.amount().amountMinor(), currency),
                message.debtor().name(),
                message.debtor().identifier(),
                message.remittanceInformation()));
    return new StatusReport(
        message.messageId(), receipt.accepted() ? "ACSC" : "RJCT", receipt.reasonCode());
  }

  /**
   * A credit transfer.
   *
   * @param messageId the rail's identifier of the message (ISO 20022 Max35Text)
   * @param creditor the beneficiary
   * @param debtor who sends the money
   * @param amount the amount
   * @param remittanceInformation what the payment is for, if given (Max140Text)
   */
  record CreditTransfer(
      @NotBlank @Size(max = 35) String messageId,
      @NotNull @Valid Creditor creditor,
      @NotNull @Valid Debtor debtor,
      @NotNull @Valid Amount amount,
      @Nullable @Size(max = 140) String remittanceInformation) {}

  /**
   * The beneficiary.
   *
   * @param identifier their account number, IBAN or CLABE
   * @param name their name
   */
  record Creditor(
      @NotBlank @Size(max = 34) String identifier, @NotBlank @Size(max = 140) String name) {}

  /**
   * Who sends the money.
   *
   * @param identifier their account number, if given
   * @param name their name
   */
  record Debtor(
      @Nullable @Size(max = 34) String identifier, @NotBlank @Size(max = 140) String name) {}

  /**
   * An amount.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record Amount(long amountMinor, @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {}

  /**
   * The status report.
   *
   * @param messageId the message it answers
   * @param status {@code ACSC} (credited) or {@code RJCT} (rejected)
   * @param reasonCode the ISO 20022 reason of a rejection
   */
  record StatusReport(String messageId, String status, @Nullable String reasonCode) {}
}
