package dev.alinedbank.payment;

import static dev.alinedbank.payment.BeneficiariesIT.customer;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.OwnedAccount;
import dev.alinedbank.platform.money.Iban;
import java.time.Duration;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Transfers to another AlinedBank customer: the funds are held, the customer confirms with a
 * one-time code bound to the amount and payee, and the hold is captured towards the payee's
 * account. Three wrong codes or an expired code cancel the payment and release the funds.
 */
class OutgoingPaymentsIT extends PaymentIntegrationTest {

  @Autowired MockMvcTester mvc;

  @Test
  void anInternalTransferSettlesOnceTheCodeIsRight() throws Exception {
    Parties parties = parties("EUR");
    String key = UUID.randomUUID().toString();

    MvcTestResult created = create(parties, key, transfer(parties, 2_500, "EUR", "sepa-instant"));
    assertThat(created).hasStatus(201);
    String id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
    assertThat(created).bodyJson().extractingPath("$.status").isEqualTo("PENDING_AUTHORISATION");
    assertThat(created).bodyJson().extractingPath("$.internal").isEqualTo(true);
    assertThat(created).bodyJson().extractingPath("$.amount.amountMinor").isEqualTo(2_500);
    assertThat(created).bodyJson().extractingPath("$.fee.amountMinor").isEqualTo(0);
    assertThat(created).bodyJson().extractingPath("$.fee.currency").isEqualTo("EUR");
    assertThat(created).bodyJson().extractingPath("$.rail").isEqualTo("sepa-instant");
    assertThat(created).bodyJson().extractingPath("$.remittanceInformation").isEqualTo("Dinner");
    assertThat(created).bodyJson().extractingPath("$.endToEndId").asString().hasSize(32);
    assertThat(created)
        .bodyJson()
        .extractingPath("$.authorisation.methods")
        .isEqualTo(List.of("OTP"));
    assertThat(created)
        .bodyJson()
        .extractingPath("$.authorisation.payeeName")
        .isEqualTo("Luis Demo");
    assertThat(created).bodyJson().extractingPath("$.authorisation.attemptsLeft").isEqualTo(3);
    assertThat(created)
        .bodyJson()
        .extractingPath("$.authorisation.expiresAt")
        .isEqualTo(CLOCK.instant().plus(Duration.ofMinutes(5)).toString());
    assertThat(created).bodyJson().extractingPath("$.settledAt").isNull();
    assertThat(HOLDS_PLACED).containsOnlyOnce("payment:" + id + ":hold");

    String code = codeOf(parties.payer());
    assertThat(create(parties, key, transfer(parties, 2_500, "EUR", "sepa-instant")))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.id")
        .isEqualTo(id);
    assertThat(HOLDS_PLACED).containsOnlyOnce("payment:" + id + ":hold");
    assertThat(codeOf(parties.payer())).isEqualTo(code);

    MvcTestResult settled = authorise(parties.payer(), id, code);
    assertThat(settled).hasStatusOk();
    assertThat(settled).bodyJson().extractingPath("$.status").isEqualTo("SETTLED");
    assertThat(settled)
        .bodyJson()
        .extractingPath("$.settledAt")
        .isEqualTo(CLOCK.instant().toString());
    assertThat(settled).bodyJson().extractingPath("$.authorisation").isNull();
    assertThat(CAPTURES)
        .containsOnlyOnce(holdFor("payment:" + id + ":hold") + " -> " + parties.payeeLedger());

    assertThat(mvc.get().uri("/api/v1/payments/" + id).with(customer(parties.payer())))
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("SETTLED");
    assertThat(authorise(parties.payer(), id, code))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("payment_not_pending");
  }

  @Test
  void threeWrongCodesCancelThePaymentAndReleaseTheFunds() throws Exception {
    Parties parties = parties("MXN");
    String id = created(parties, transfer(parties, 10_000, "MXN", "spei"));
    String wrong = codeOf(parties.payer()).equals("000000") ? "111111" : "000000";

    MvcTestResult first = authorise(parties.payer(), id, wrong);
    assertThat(first).hasStatus(422).bodyJson().extractingPath("$.code").isEqualTo("invalid_otp");
    assertThat(first).bodyJson().extractingPath("$.title").isEqualTo("That code is not right");
    assertThat(first).bodyJson().extractingPath("$.errors[0].field").isEqualTo("otp");
    assertThat(first)
        .bodyJson()
        .extractingPath("$.errors[0].message")
        .isEqualTo("That code is not right. 2 attempts left.");
    assertThat(mvc.get().uri("/api/v1/payments/" + id).with(customer(parties.payer())))
        .bodyJson()
        .extractingPath("$.authorisation.attemptsLeft")
        .isEqualTo(2);
    assertThat(authorise(parties.payer(), id, wrong)).hasStatus(422);

    MvcTestResult cancelled = authorise(parties.payer(), id, wrong);
    assertThat(cancelled).hasStatusOk();
    assertThat(cancelled).bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
    assertThat(cancelled).bodyJson().extractingPath("$.rejectionReason").isNotNull();
    assertThat(RELEASES).containsOnlyOnce(holdFor("payment:" + id + ":hold"));
    assertThat(CAPTURES)
        .noneMatch(capture -> capture.startsWith(holdFor("payment:" + id + ":hold").toString()));
    assertThat(authorise(parties.payer(), id, codeOf(parties.payer()))).hasStatus(409);
  }

  @Test
  void anExpiredCodeCancelsThePayment() throws Exception {
    Parties parties = parties("EUR");
    String id = created(parties, transfer(parties, 700, "EUR", "sepa-credit-transfer"));
    String code = codeOf(parties.payer());

    CLOCK.advance(Duration.ofMinutes(5).plusSeconds(1));

    assertThat(mvc.get().uri("/api/v1/payments/" + id).with(customer(parties.payer())))
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("CANCELLED");
    assertThat(RELEASES).containsOnlyOnce(holdFor("payment:" + id + ":hold"));
    assertThat(authorise(parties.payer(), id, code)).hasStatus(409);
  }

  @Test
  void aPayeeAccountClosedMeanwhileRejectsThePaymentAndReleasesTheFunds() throws Exception {
    Parties parties = parties("EUR");
    String id = created(parties, transfer(parties, 900, "EUR", "sepa-instant"));
    CLOSED_LEDGER_ACCOUNTS.add(parties.payeeLedger());

    MvcTestResult rejected = authorise(parties.payer(), id, codeOf(parties.payer()));

    assertThat(rejected).hasStatusOk();
    assertThat(rejected).bodyJson().extractingPath("$.status").isEqualTo("REJECTED");
    assertThat(rejected).bodyJson().extractingPath("$.rejectionReason").isNotNull();
    assertThat(RELEASES).containsOnlyOnce(holdFor("payment:" + id + ":hold"));
  }

  @Test
  void anOrderThatCannotBePaidIsRefusedWithItsReason() {
    Parties parties = parties("EUR");
    Parties pesos = parties("MXN");

    assertThat(code(parties, transfer(parties, 2_500, "MXN", "sepa-instant")))
        .isEqualTo("currency_mismatch");
    assertThat(code(parties, transfer(pesos, 2_500, "EUR", "sepa-instant")))
        .isEqualTo("debtor_account_not_found");
    assertThat(code(parties, transfer(parties, AVAILABLE + 1, "EUR", "sepa-instant")))
        .isEqualTo("insufficient_funds");
    assertThat(code(parties, transfer(parties, 2_500, "EUR", "swift")))
        .isEqualTo("unsupported_rail");
    assertThat(code(parties, transfer(parties, 0, "EUR", "sepa-instant")))
        .isEqualTo("validation_failed");
    assertThat(
            code(
                parties,
                payment(parties.payerAccount(), "Elsewhere", "DE89370400440532013000", 100, "EUR")))
        .isEqualTo("external_transfers_unavailable");
    assertThat(
            code(parties, payment(parties.payerAccount(), "Me", parties.payerIban(), 100, "EUR")))
        .isEqualTo("same_account");
    assertThat(
            code(parties, payment(parties.payerAccount(), "Pesos", pesos.payeeIban(), 100, "EUR")))
        .isEqualTo("currency_mismatch");
  }

  @Test
  void refusalsHaveTitlesAndAnInvalidPayeeNumberPointsAtItsField() {
    Parties parties = parties("EUR");
    MvcTestResult invalid =
        create(
            parties,
            UUID.randomUUID().toString(),
            payment(parties.payerAccount(), "Luis", "ES9121000418450200051333", 100, "EUR"));
    assertThat(invalid)
        .bodyJson()
        .extractingPath("$.errors[0].field")
        .isEqualTo("creditor.identifier");

    MvcTestResult poor =
        create(
            parties,
            UUID.randomUUID().toString(),
            transfer(parties, AVAILABLE + 1, "EUR", "sepa-instant"));
    assertThat(poor)
        .bodyJson()
        .extractingPath("$.title")
        .isEqualTo("There is not enough money in the account");
  }

  @Test
  void aKeyIsForOneOrderAndAPaymentIsItsOwnersOnly() throws Exception {
    Parties parties = parties("EUR");
    String key = UUID.randomUUID().toString();
    MvcTestResult first = create(parties, key, transfer(parties, 100, "EUR", "sepa-instant"));
    String id = JsonPath.read(first.getResponse().getContentAsString(), "$.id");

    assertThat(create(parties, key, transfer(parties, 101, "EUR", "sepa-instant")))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("idempotency_key_reused");
    assertThat(
            mvc.post()
                .uri("/api/v1/payments")
                .with(customer(parties.payer()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(transfer(parties, 100, "EUR", "sepa-instant")))
        .hasStatus(400);
    assertThat(mvc.get().uri("/api/v1/payments/" + id).with(customer(UUID.randomUUID())))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("payment_not_found");
    assertThat(
            mvc.post()
                .uri("/api/v1/payments/" + id + "/authorisation")
                .with(customer(parties.payer()))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\": \"PASSKEY\", \"passkeyAssertion\": {}}"))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("authorisation_method_unavailable");
  }

  /**
   * A payer with an account and a payee with another, in one currency.
   *
   * @param payer the payer
   * @param payerAccount the payer's account
   * @param payerIban the payer's account number
   * @param payeeIban the payee's account number
   * @param payeeLedger the payee's ledger account
   */
  record Parties(
      UUID payer, UUID payerAccount, String payerIban, String payeeIban, UUID payeeLedger) {}

  private static Parties parties(String currency) {
    UUID payer = UUID.randomUUID();
    UUID payerAccount = UUID.randomUUID();
    UUID payerLedger = UUID.randomUUID();
    String payerIban = newNumber(currency);
    String payeeIban = newNumber(currency);
    UUID payeeLedger = UUID.randomUUID();
    Currency money = Currency.getInstance(currency);
    OWNED.put(payerAccount, new OwnedAccount(payerAccount, payer, payerLedger, money, "ACTIVE"));
    ACCOUNTS.put(payerIban, new CreditedAccount(payerAccount, payerLedger, money, "ACTIVE"));
    ACCOUNTS.put(payeeIban, new CreditedAccount(UUID.randomUUID(), payeeLedger, money, "ACTIVE"));
    return new Parties(payer, payerAccount, payerIban, payeeIban, payeeLedger);
  }

  private static String newNumber(String currency) {
    long digits = ThreadLocalRandom.current().nextLong(1_000_000L, 10_000_000L);
    if (currency.equals("MXN")) {
      String body = "9991800000" + digits;
      int[] weights = {3, 7, 1};
      int sum = 0;
      for (int i = 0; i < 17; i++) {
        sum += (body.charAt(i) - '0') * weights[i % 3] % 10;
      }
      return body + (10 - sum % 10) % 10;
    }
    return Iban.fromBban("ES", "9999000145000" + digits).value();
  }

  private static String transfer(Parties parties, long amount, String currency, String rail) {
    return """
    {"debtorAccountId": "%s",
     "creditor": {"name": "Luis Demo", "identifier": {"kind": "%s", "value": "%s"}},
     "amount": {"amountMinor": %d, "currency": "%s"},
     "rail": "%s", "remittanceInformation": "Dinner", "payeeVerification": null}
    """
        .formatted(
            parties.payerAccount(),
            parties.payeeIban().length() == 18 ? "CLABE" : "IBAN",
            parties.payeeIban(),
            amount,
            currency,
            rail);
  }

  private static String payment(
      UUID debtor, String name, String number, long amount, String currency) {
    return """
    {"debtorAccountId": "%s",
     "creditor": {"name": "%s", "identifier": {"kind": "%s", "value": "%s"}},
     "amount": {"amountMinor": %d, "currency": "%s"}, "rail": "sepa-instant"}
    """
        .formatted(
            debtor, name, number.length() == 18 ? "CLABE" : "IBAN", number, amount, currency);
  }

  private MvcTestResult create(Parties parties, String key, String body) {
    return mvc.post()
        .uri("/api/v1/payments")
        .with(customer(parties.payer()))
        .header("Idempotency-Key", key)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  private String created(Parties parties, String body) throws Exception {
    MvcTestResult created = create(parties, UUID.randomUUID().toString(), body);
    assertThat(created).hasStatus(201);
    return JsonPath.read(created.getResponse().getContentAsString(), "$.id");
  }

  private String code(Parties parties, String body) {
    MvcTestResult refused = create(parties, UUID.randomUUID().toString(), body);
    assertThat(refused.getResponse().getStatus()).isBetween(400, 499);
    try {
      return JsonPath.read(refused.getResponse().getContentAsString(), "$.code");
    } catch (Exception unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  private static String codeOf(UUID customer) {
    return java.util.Objects.requireNonNull(CODES.get(customer), "no code was sent");
  }

  private MvcTestResult authorise(UUID payer, String id, String otp) {
    return mvc.post()
        .uri("/api/v1/payments/" + id + "/authorisation")
        .with(customer(payer))
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"method\": \"OTP\", \"otp\": \"" + otp + "\"}")
        .exchange();
  }
}
