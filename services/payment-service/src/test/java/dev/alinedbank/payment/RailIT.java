package dev.alinedbank.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import dev.alinedbank.payment.domain.CreditedAccount;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The rail's endpoint: a credit transfer (a simplified pacs.008) is answered with a status report
 * (a simplified pacs.002), ACSC when the beneficiary's account was credited and RJCT with a reason
 * otherwise. Every message is decided once; only the rail, with {@code rail:inbound}, may call it.
 */
class RailIT extends PaymentIntegrationTest {

  @Autowired MockMvcTester mvc;

  @Test
  void aCreditTransferToAKnownAccountIsSettledOnce() {
    String iban = "ES80999900014500" + String.format("%08d", (int) (Math.random() * 1e8));
    ACCOUNTS.put(
        iban,
        new CreditedAccount(
            UUID.randomUUID(), UUID.randomUUID(), Currency.getInstance("EUR"), "ACTIVE"));
    String messageId = "MSG" + UUID.randomUUID().toString().substring(0, 20);

    MvcTestResult report = send("SEPA", message(messageId, iban, 125_050, "EUR"));

    assertThat(report).hasStatusOk();
    assertThat(report).bodyJson().extractingPath("$.messageId").isEqualTo(messageId);
    assertThat(report).bodyJson().extractingPath("$.status").isEqualTo("ACSC");
    assertThat(send("SEPA", message(messageId, iban, 125_050, "EUR")))
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("ACSC");
    assertThat(DEPOSITS.stream().filter(("rail:sepa:" + messageId)::equals)).hasSize(1);
  }

  @Test
  void anUnknownAccountOrAWrongCurrencyIsRejectedWithItsReason() {
    assertThat(
            send(
                "SEPA",
                message(
                    "MSG-UNKNOWN-" + UUID.randomUUID().toString().substring(0, 8),
                    "ES0000000000000000000000",
                    100,
                    "EUR")))
        .bodyJson()
        .extractingPath("$.reasonCode")
        .isEqualTo("AC01");
    assertThat(
            send(
                "SPEI",
                message(
                    "MSG-CCY-" + UUID.randomUUID().toString().substring(0, 8),
                    "999180000000000028",
                    100,
                    "EUR")))
        .bodyJson()
        .extractingPath("$.reasonCode")
        .isEqualTo("AM03");
  }

  @Test
  void onlyTheRailMaySendAndOnlyKnownSchemesExist() {
    assertThat(
            mvc.post()
                .uri("/internal/v1/rails/SEPA/credit-transfers")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(message("MSG-X", "ES00", 1, "EUR")))
        .hasStatus(403);
    assertThat(send("SWIFT", message("MSG-Y", "ES00", 1, "EUR"))).hasStatus(400);
    assertThat(send("SEPA", "{\"messageId\": \"\"}")).hasStatus(422);
  }

  private MvcTestResult send(String scheme, String body) {
    return mvc.post()
        .uri("/internal/v1/rails/" + scheme + "/credit-transfers")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_rail:inbound")))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  private static String message(String messageId, String creditor, long amount, String currency) {
    return """
    {"messageId": "%s",
     "creditor": {"identifier": "%s", "name": "Ana Demo"},
     "debtor": {"identifier": "DE89370400440532013000", "name": "Acme GmbH"},
     "amount": {"amountMinor": %d, "currency": "%s"},
     "remittanceInformation": "Invoice 7"}
    """
        .formatted(messageId, creditor, amount, currency);
  }
}
