package dev.alinedbank.payment.adapter.in.web;

import dev.alinedbank.payment.adapter.in.web.WebViews.IdentifierView;
import dev.alinedbank.payment.adapter.in.web.WebViews.MoneyView;
import dev.alinedbank.payment.application.OutgoingPayments;
import dev.alinedbank.payment.application.OutgoingPayments.Ordered;
import dev.alinedbank.payment.application.OutgoingPayments.PaymentOrder;
import dev.alinedbank.payment.domain.OutgoingPayment;
import dev.alinedbank.payment.domain.PaymentFailures;
import dev.alinedbank.payment.domain.PaymentRecord;
import dev.alinedbank.platform.money.Money;
import dev.alinedbank.platform.security.CurrentPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The front-end's {@code /payments}, for customers only. */
@RestController
@RequestMapping("/api/v1/payments")
class PaymentsController {

  /** The use cases. */
  private final OutgoingPayments payments;

  /**
   * Creates the controller.
   *
   * @param payments the use cases
   */
  PaymentsController(OutgoingPayments payments) {
    this.payments = payments;
  }

  /**
   * Orders a payment. A repeated Idempotency-Key answers 200 with the payment it created.
   *
   * @param caller the customer
   * @param idempotencyKey the customer's key for this order
   * @param request the order
   * @return 201 with the payment waiting for authorisation, or 200 for a repeat
   */
  @PostMapping
  ResponseEntity<PaymentView> create(
      CurrentPrincipal caller,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody PaymentInput request) {
    Ordered ordered =
        payments.order(BeneficiariesController.customer(caller), idempotencyKey, request.toOrder());
    PaymentView view = PaymentView.of(ordered.payment());
    if (!ordered.created()) {
      return ResponseEntity.ok(view);
    }
    return ResponseEntity.created(URI.create("/api/v1/payments/" + view.id())).body(view);
  }

  /**
   * Reads one of the caller's payments.
   *
   * @param caller the customer
   * @param id the payment
   * @return the payment
   */
  @GetMapping("/{id}")
  PaymentView get(CurrentPrincipal caller, @PathVariable String id) {
    return PaymentView.of(
        payments.find(
            BeneficiariesController.customer(caller),
            BeneficiariesController.ids(id, PaymentFailures.paymentNotFound())));
  }

  /**
   * Authorises one of the caller's payments.
   *
   * @param caller the customer
   * @param id the payment
   * @param idempotencyKey required by the contract; the payment's own state makes repeats safe
   * @param request the method and the code
   * @return the payment after authorisation
   */
  @PostMapping("/{id}/authorisation")
  PaymentView authorise(
      CurrentPrincipal caller,
      @PathVariable String id,
      @RequestHeader("Idempotency-Key") String idempotencyKey,
      @Valid @RequestBody AuthorisationInput request) {
    return PaymentView.of(
        payments.authorise(
            BeneficiariesController.customer(caller),
            BeneficiariesController.ids(id, PaymentFailures.paymentNotFound()),
            request.method(),
            request.otp()));
  }

  /**
   * The front-end's {@code PaymentInput}.
   *
   * @param debtorAccountId the account to pay from
   * @param creditor the payee
   * @param beneficiaryId the saved beneficiary used, if any; informative
   * @param amount the amount
   * @param rail the rail chosen
   * @param remittanceInformation what it is for, if given
   * @param payeeVerification what verification of payee said, if anything; not kept
   */
  record PaymentInput(
      @NotNull UUID debtorAccountId,
      @NotNull @Valid Creditor creditor,
      @Nullable String beneficiaryId,
      @NotNull @Valid PositiveMoney amount,
      @NotBlank String rail,
      @Nullable @Size(max = 140) String remittanceInformation,
      @Nullable String payeeVerification) {

    /**
     * Converts to the order.
     *
     * @return the order
     */
    PaymentOrder toOrder() {
      return new PaymentOrder(
          debtorAccountId,
          creditor.name().strip(),
          creditor.identifier().kind(),
          creditor.identifier().value(),
          Money.of(amount.amountMinor(), amount.currency()),
          rail,
          remittanceInformation);
    }
  }

  /**
   * A positive amount.
   *
   * @param amountMinor minor units, positive
   * @param currency ISO 4217 code
   */
  record PositiveMoney(
      @Positive long amountMinor, @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {}

  /**
   * The payee of an order.
   *
   * @param name their name
   * @param identifier their account number
   */
  record Creditor(
      @NotBlank @Size(max = 70) String name, @NotNull @Valid IdentifierView identifier) {}

  /**
   * The front-end's {@code AuthorisationInput}.
   *
   * @param method {@code OTP} or {@code PASSKEY}
   * @param otp the six-digit code, for {@code OTP}
   * @param passkeyAssertion the WebAuthn assertion, for {@code PASSKEY}
   */
  record AuthorisationInput(
      @NotNull @Pattern(regexp = "OTP|PASSKEY") String method,
      @Nullable @Pattern(regexp = "\\d{6}") String otp,
      @Nullable Map<String, Object> passkeyAssertion) {}

  /**
   * The front-end's {@code Payment}.
   *
   * @param id the payment
   * @param status its status
   * @param debtorAccountId the account paid from
   * @param creditor the payee
   * @param amount the amount
   * @param fee the fee: none between AlinedBank customers
   * @param rail the rail chosen
   * @param internal whether the payee is an AlinedBank customer
   * @param remittanceInformation what it is for
   * @param endToEndId the ISO 20022 end-to-end identification
   * @param authorisation the challenge, while it waits for one
   * @param rejectionReason why it was rejected or cancelled
   * @param createdAt when it was ordered
   * @param settledAt when it settled
   */
  record PaymentView(
      UUID id,
      String status,
      UUID debtorAccountId,
      Creditor creditor,
      MoneyView amount,
      MoneyView fee,
      String rail,
      boolean internal,
      @Nullable String remittanceInformation,
      String endToEndId,
      @Nullable AuthorisationView authorisation,
      @Nullable String rejectionReason,
      Instant createdAt,
      @Nullable Instant settledAt) {

    /**
     * Converts a payment.
     *
     * @param payment the payment
     * @return its view
     */
    static PaymentView of(PaymentRecord payment) {
      OutgoingPayment order = payment.order();
      boolean pending = PaymentRecord.PENDING_AUTHORISATION.equals(payment.status());
      return new PaymentView(
          order.id(),
          payment.status(),
          order.debtor().accountId(),
          new Creditor(order.creditorName(), IdentifierView.of(order.creditorIdentifier())),
          MoneyView.of(order.amount()),
          MoneyView.of(Money.zero(order.amount().currency())),
          order.rail(),
          true,
          order.remittanceInformation(),
          order.endToEndId(),
          pending
              ? new AuthorisationView(
                  order.id(),
                  List.of("OTP"),
                  MoneyView.of(order.amount()),
                  order.creditorName(),
                  null,
                  null,
                  payment.attemptsLeft(),
                  payment.authorisation().expiresAt())
              : null,
          payment.reason(),
          order.createdAt(),
          payment.settledAt());
    }
  }

  /**
   * The front-end's {@code Authorisation}: the challenge, bound to amount and payee.
   *
   * @param id the challenge, the payment's id
   * @param methods the methods offered
   * @param amount the amount the code confirms
   * @param payeeName the payee the code confirms
   * @param otpDestination where the code went, masked; always null, as customers have no phone
   *     numbers on file
   * @param passkeyChallenge always null, as passkeys are not offered
   * @param attemptsLeft the wrong codes still allowed
   * @param expiresAt when the code expires
   */
  record AuthorisationView(
      UUID id,
      List<String> methods,
      MoneyView amount,
      String payeeName,
      @Nullable String otpDestination,
      @Nullable String passkeyChallenge,
      int attemptsLeft,
      Instant expiresAt) {}
}
