package dev.alinedbank.payment.adapter.out.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dev.alinedbank.platform.money.Money;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Deposits posted to the ledger: a DEPOSIT that debits the currency's nostro, looked up once in the
 * chart of accounts, and credits the beneficiary's ledger account, keyed by the rail message; a
 * retry the ledger answers with 200 is the same transaction; a failing ledger is unavailable.
 */
class HttpLedgerPostingsTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final String NOSTRO = "00000000-0000-4000-8000-00000000e001";

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ledger.test");
  private final MockRestServiceServer ledger = MockRestServiceServer.bindTo(builder).build();
  private final HttpLedgerPostings postings = new HttpLedgerPostings(builder.build());

  @Test
  void postsADepositFromTheNostro() {
    UUID beneficiary = UUID.randomUUID();
    UUID transaction = UUID.randomUUID();
    chartOfAccounts();
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/transactions"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.idempotencyKey").value("rail:sepa:msg-1"))
        .andExpect(jsonPath("$.type").value("DEPOSIT"))
        .andExpect(jsonPath("$.externalRef").value("msg-1"))
        .andExpect(jsonPath("$.entries[0].accountId").value(NOSTRO))
        .andExpect(jsonPath("$.entries[0].side").value("DEBIT"))
        .andExpect(jsonPath("$.entries[1].accountId").value(beneficiary.toString()))
        .andExpect(jsonPath("$.entries[1].side").value("CREDIT"))
        .andExpect(jsonPath("$.entries[1].amount.amountMinor").value(125_050))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"id\": \"" + transaction + "\"}"));
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/transactions"))
        .andRespond(withSuccess("{\"id\": \"" + transaction + "\"}", MediaType.APPLICATION_JSON));

    assertThat(
            postings.deposit("rail:sepa:msg-1", EUR, beneficiary, Money.of(125_050, EUR), "msg-1"))
        .isEqualTo(transaction);
    assertThat(
            postings.deposit("rail:sepa:msg-1", EUR, beneficiary, Money.of(125_050, EUR), "msg-1"))
        .isEqualTo(transaction);
    ledger.verify();
  }

  @Test
  void aFailingLedgerIsUnavailable() {
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/system-accounts?currency=EUR"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> postings.deposit("k", EUR, UUID.randomUUID(), Money.of(1, EUR), "msg"))
        .hasFieldOrPropertyWithValue("code", "ledger_unavailable");
  }

  private void chartOfAccounts() {
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/system-accounts?currency=EUR"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                """
                {"items": [
                  {"id": "00000000-0000-4000-8000-00000000e002", "code": "EUR.CLEARING"},
                  {"id": "%s", "code": "EUR.NOSTRO"}
                ]}
                """
                    .formatted(NOSTRO),
                MediaType.APPLICATION_JSON));
  }
}
