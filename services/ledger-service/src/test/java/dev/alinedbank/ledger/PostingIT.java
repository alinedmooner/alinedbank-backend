package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.creditBalance;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static dev.alinedbank.ledger.LedgerFixtures.drift;
import static dev.alinedbank.ledger.LedgerFixtures.execute;
import static dev.alinedbank.ledger.LedgerFixtures.number;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The postings API: other services post balanced transactions with the {@code ledger:post} scope
 * and read them back with {@code ledger:read}. A key derived from the cause makes a retry safe.
 * Every refusal is a problem details response with a stable code, and records nothing.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PostingIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Autowired MockMvcTester mvc;

  @Test
  void postsATransactionAndReadsItBack() throws SQLException {
    UUID ana = customer().id();
    String key = "rail:sepa:" + UUID.randomUUID();

    MvcTestResult posted = post(transfer(key, EUR_NOSTRO, ana, 10_000, "EUR"));

    assertThat(posted).hasStatus(201);
    String id = idFromLocation(posted);
    assertThat(posted).bodyJson().extractingPath("$.id").isEqualTo(id);
    assertThat(posted).bodyJson().extractingPath("$.idempotencyKey").isEqualTo(key);
    assertThat(posted)
        .bodyJson()
        .extractingPath("$.entries[1].accountId")
        .isEqualTo(ana.toString());
    assertThat(posted).bodyJson().extractingPath("$.entries[1].side").isEqualTo("CREDIT");
    assertThat(posted)
        .bodyJson()
        .extractingPath("$.entries[1].amount.amountMinor")
        .isEqualTo(10_000);
    assertThat(posted).bodyJson().extractingPath("$.entries[1].amount.currency").isEqualTo("EUR");
    assertThat(creditBalance(ana)).isEqualTo(10_000);
    assertThat(drift()).isZero();

    assertThat(
            mvc.get()
                .uri("/internal/v1/transactions/" + id)
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.type")
        .isEqualTo("DEPOSIT");
    assertThat(
            mvc.get()
                .uri("/internal/v1/transactions/" + UUID.randomUUID())
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("transaction_not_found");
  }

  @Test
  void aRetryGetsTheSameTransactionAndAReusedKeyIsRefused() throws SQLException {
    UUID ana = customer().id();
    String key = "rail:sepa:" + UUID.randomUUID();
    MvcTestResult first = post(transfer(key, EUR_NOSTRO, ana, 500, "EUR"));

    MvcTestResult retry = post(transfer(key, EUR_NOSTRO, ana, 500, "EUR"));

    assertThat(retry).hasStatusOk();
    assertThat(retry).bodyJson().extractingPath("$.id").isEqualTo(idFromLocation(first));
    assertThat(creditBalance(ana)).isEqualTo(500);
    assertThat(post(transfer(key, EUR_NOSTRO, ana, 501, "EUR")))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("idempotency_key_reused");
  }

  @Test
  void refusalsHaveStableCodesAndRecordNothing() throws SQLException {
    UUID ana = customer().id();
    long transactionsBefore = number("SELECT count(*) FROM journal_transaction");

    assertThat(post(transfer("t:" + UUID.randomUUID(), ana, EUR_CLEARING, 1, "EUR")))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("insufficient_funds");
    assertThat(post(transfer("t:" + UUID.randomUUID(), EUR_NOSTRO, UUID.randomUUID(), 1, "EUR")))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
    assertThat(post(transfer("t:" + UUID.randomUUID(), EUR_NOSTRO, ana, 1, "MXN")))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("invalid_posting");
    assertThat(post(transfer("t:" + UUID.randomUUID(), EUR_NOSTRO, ana, 1, "XYZ")))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("invalid_posting");
    assertThat(
            post(
                """
                {"idempotencyKey": "t:unbalanced", "type": "DEPOSIT", "entries": [
                  {"accountId": "%s", "side": "DEBIT", "amount": {"amountMinor": 2, "currency": "EUR"}},
                  {"accountId": "%s", "side": "CREDIT", "amount": {"amountMinor": 1, "currency": "EUR"}}
                ]}
                """
                    .formatted(EUR_NOSTRO, ana)))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unbalanced_transaction");
    assertThat(
            post(
                """
                {"idempotencyKey": "t:one-entry", "type": "DEPOSIT", "entries": [
                  {"accountId": "%s", "side": "DEBIT", "amount": {"amountMinor": 2, "currency": "EUR"}}
                ]}
                """
                    .formatted(EUR_NOSTRO)))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("validation_failed");
    execute("UPDATE ledger_account SET status = 'BLOCKED' WHERE id = '" + ana + "'");
    assertThat(post(transfer("t:" + UUID.randomUUID(), EUR_NOSTRO, ana, 1, "EUR")))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_open");

    assertThat(number("SELECT count(*) FROM journal_transaction")).isEqualTo(transactionsBefore);
  }

  @Test
  void postingNeedsTheLedgerPostScope() throws SQLException {
    UUID ana = customer().id();

    assertThat(
            mvc.post()
                .uri("/internal/v1/transactions")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(transfer("t:" + UUID.randomUUID(), EUR_NOSTRO, ana, 1, "EUR")))
        .hasStatus(403);
    assertThat(
            mvc.post()
                .uri("/internal/v1/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(transfer("t:" + UUID.randomUUID(), EUR_NOSTRO, ana, 1, "EUR")))
        .hasStatus(401);
  }

  private static String idFromLocation(MvcTestResult created) {
    return requireNonNull(created.getResponse().getHeader("Location")).replaceAll(".*/", "");
  }

  private MvcTestResult post(String body) {
    return mvc.post()
        .uri("/internal/v1/transactions")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  private static String transfer(String key, UUID from, UUID to, long amount, String currency) {
    return """
    {"idempotencyKey": "%s", "type": "DEPOSIT", "externalRef": "sepa-1", "entries": [
      {"accountId": "%s", "side": "DEBIT", "amount": {"amountMinor": %d, "currency": "%s"}},
      {"accountId": "%s", "side": "CREDIT", "amount": {"amountMinor": %d, "currency": "%s"}}
    ]}
    """
        .formatted(key, from, amount, currency, to, amount, currency);
  }
}
