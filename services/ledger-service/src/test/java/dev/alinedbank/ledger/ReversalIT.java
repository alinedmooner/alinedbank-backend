package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.creditBalance;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static dev.alinedbank.ledger.LedgerFixtures.drift;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import java.sql.SQLException;
import java.util.List;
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
 * Reversals over the internal API: a transaction is reversed once, by the exact mirror of its
 * entries, idempotently by the reversal's key. A reversal is never reversed, and it may not
 * overdraw a customer.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReversalIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Autowired MockMvcTester mvc;
  @Autowired Posting posting;

  @Test
  void reversesATransactionOnce() throws SQLException {
    UUID ana = customer().id();
    UUID deposit = move("rail:" + UUID.randomUUID(), EUR_NOSTRO, ana, 10_000);

    MvcTestResult reversed = reverse(deposit, "rail:reverse:" + deposit);

    assertThat(reversed).hasStatus(201);
    assertThat(reversed).bodyJson().extractingPath("$.type").isEqualTo("REVERSAL");
    assertThat(reversed)
        .bodyJson()
        .extractingPath("$.reversesTransactionId")
        .isEqualTo(deposit.toString());
    assertThat(reversed).bodyJson().extractingPath("$.entries[1].side").isEqualTo("DEBIT");
    assertThat(creditBalance(ana)).isZero();
    assertThat(reverse(deposit, "rail:reverse:" + deposit)).hasStatusOk();
    assertThat(reverse(deposit, "another-key"))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("already_reversed");
    assertThat(creditBalance(ana)).isZero();
    assertThat(drift()).isZero();
  }

  @Test
  void aReversalIsNeverReversedAndNeverOverdrawsACustomer() throws SQLException {
    UUID ana = customer().id();
    UUID deposit = move("rail:" + UUID.randomUUID(), EUR_NOSTRO, ana, 1_000);
    move("card:" + UUID.randomUUID(), ana, EUR_CLEARING, 600);

    assertThat(reverse(deposit, "rail:reverse:" + deposit))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("insufficient_funds");

    UUID small = move("rail:" + UUID.randomUUID(), EUR_NOSTRO, ana, 100);
    MvcTestResult reversal = reverse(small, "rail:reverse:" + small);
    String reversalId =
        requireNonNull(reversal.getResponse().getHeader("Location")).replaceAll(".*/", "");
    assertThat(reverse(UUID.fromString(reversalId), "again"))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("reversal_of_reversal");
    assertThat(reverse(UUID.randomUUID(), "unknown"))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("transaction_not_found");
  }

  private MvcTestResult reverse(UUID transaction, String key) {
    return mvc.post()
        .uri("/internal/v1/transactions/" + transaction + "/reversal")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"idempotencyKey\": \"" + key + "\"}")
        .exchange();
  }

  private UUID move(String key, UUID from, UUID to, long amount) {
    return posting
        .post(
            new PostingRequest(
                key,
                "INTERNAL_TRANSFER",
                null,
                List.of(
                    new Leg(from, Side.DEBIT, Money.of(amount, EUR)),
                    new Leg(to, Side.CREDIT, Money.of(amount, EUR)))))
        .transaction()
        .id();
  }
}
