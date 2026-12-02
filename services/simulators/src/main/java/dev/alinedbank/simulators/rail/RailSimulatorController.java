package dev.alinedbank.simulators.rail;

import dev.alinedbank.platform.security.ServiceRestClients;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/**
 * Plays a payment rail: {@code POST /simulator/v1/rail/{scheme}/incoming} makes another bank's
 * customer pay one of this bank's accounts. The simulator sends payment-service a credit transfer
 * (the essentials of a pacs.008) with the rail's own token and answers with the bank's status
 * report.
 */
@RestController
class RailSimulatorController {

  /** payment-service, with the rail's token. */
  private final RestClient bank;

  /**
   * Creates the simulator.
   *
   * @param clients builds clients with the rail's token
   * @param properties where the rail delivers
   */
  RailSimulatorController(ServiceRestClients clients, RailProperties properties) {
    this.bank = clients.forRegistration(properties.registration(), properties.paymentServiceUrl());
  }

  /**
   * Sends an incoming payment to the bank.
   *
   * @param scheme {@code SEPA} or {@code SPEI}
   * @param payment who pays whom, how much and why
   * @return the bank's status report
   */
  @PostMapping("/simulator/v1/rail/{scheme}/incoming")
  StatusReport incoming(@PathVariable Scheme scheme, @Valid @RequestBody IncomingPayment payment) {
    String messageId =
        payment.messageId() != null
            ? payment.messageId()
            : "SIM" + UUID.randomUUID().toString().replace("-", "");
    CreditTransfer message =
        new CreditTransfer(
            messageId,
            new Party(payment.creditorIdentifier().replaceAll("\\s", ""), payment.creditorName()),
            new Party(payment.debtorIdentifier(), payment.debtorName()),
            new Amount(payment.amountMinor(), payment.currency()),
            payment.remittanceInformation());
    StatusReport report =
        bank.post()
            .uri("/internal/v1/rails/{scheme}/credit-transfers", scheme)
            .contentType(MediaType.APPLICATION_JSON)
            .body(message)
            .retrieve()
            .body(StatusReport.class);
    if (report == null) {
      throw new IllegalStateException("The bank answered without a status report");
    }
    return report;
  }

  /**
   * A payment to send.
   *
   * @param messageId the rail message's id; invented when absent, given to replay a message
   * @param creditorIdentifier the beneficiary's IBAN or CLABE, in any grouping
   * @param creditorName the beneficiary's name
   * @param amountMinor the amount in minor units
   * @param currency its ISO 4217 code
   * @param debtorName who pays
   * @param debtorIdentifier the payer's account number, if any
   * @param remittanceInformation what the payment is for, if anything
   */
  record IncomingPayment(
      @Nullable @Size(max = 35) String messageId,
      @NotBlank String creditorIdentifier,
      @NotBlank String creditorName,
      long amountMinor,
      @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
      @NotBlank String debtorName,
      @Nullable String debtorIdentifier,
      @Nullable @Size(max = 140) String remittanceInformation) {}

  /**
   * The rail message.
   *
   * @param messageId its id
   * @param creditor the beneficiary
   * @param debtor the payer
   * @param amount the amount
   * @param remittanceInformation what it is for
   */
  record CreditTransfer(
      String messageId,
      Party creditor,
      Party debtor,
      Amount amount,
      @Nullable String remittanceInformation) {}

  /**
   * A party of the payment.
   *
   * @param identifier their account number, if known
   * @param name their name
   */
  record Party(@Nullable String identifier, String name) {}

  /**
   * An amount.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record Amount(long amountMinor, String currency) {}

  /**
   * The bank's answer.
   *
   * @param messageId the message it answers
   * @param status {@code ACSC} or {@code RJCT}
   * @param reasonCode the reason of a rejection
   */
  record StatusReport(String messageId, String status, @Nullable String reasonCode) {}
}
