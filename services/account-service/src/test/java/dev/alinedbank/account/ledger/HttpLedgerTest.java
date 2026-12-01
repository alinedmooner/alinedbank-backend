package dev.alinedbank.account.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dev.alinedbank.platform.error.ErrorCategory;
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
 * account-service's client of the ledger's internal API: it opens the ledger account of an account
 * (owner) and reads balances; a ledger that fails or does not answer is {@code ledger_unavailable}.
 */
class HttpLedgerTest {

  private static final Currency EUR = Currency.getInstance("EUR");

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ledger.test");
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final HttpLedger ledger = new HttpLedger(builder.build());

  @Test
  void opensTheLedgerAccountOfAnOwner() {
    UUID owner = UUID.randomUUID();
    UUID ledgerAccount = UUID.randomUUID();
    server
        .expect(requestTo("http://ledger.test/internal/v1/accounts"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(jsonPath("$.ownerRef").value(owner.toString()))
        .andExpect(jsonPath("$.currency").value("EUR"))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    "{\"id\": \""
                        + ledgerAccount
                        + "\", \"currency\": \"EUR\", \"status\": \"OPEN\"}"));

    assertThat(ledger.openAccount(owner, EUR)).isEqualTo(ledgerAccount);
    server.verify();
  }

  @Test
  void readsABalance() {
    UUID ledgerAccount = UUID.randomUUID();
    server
        .expect(requestTo("http://ledger.test/internal/v1/accounts/" + ledgerAccount + "/balance"))
        .andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                """
                {"accountId": "%s",
                 "ledgerBalance": {"amountMinor": 10000, "currency": "EUR"},
                 "held": {"amountMinor": 3000, "currency": "EUR"},
                 "overdraftLimit": {"amountMinor": 500, "currency": "EUR"},
                 "available": {"amountMinor": 7500, "currency": "EUR"}}
                """
                    .formatted(ledgerAccount),
                MediaType.APPLICATION_JSON));

    assertThat(ledger.balance(ledgerAccount))
        .isEqualTo(
            new LedgerBalance(Money.of(10_000, EUR), Money.of(7_500, EUR), Money.of(500, EUR)));
  }

  @Test
  void aFailingLedgerIsUnavailable() {
    UUID ledgerAccount = UUID.randomUUID();
    server
        .expect(requestTo("http://ledger.test/internal/v1/accounts/" + ledgerAccount + "/balance"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> ledger.balance(ledgerAccount))
        .hasFieldOrPropertyWithValue("code", "ledger_unavailable")
        .hasFieldOrPropertyWithValue("category", ErrorCategory.UNAVAILABLE);
  }
}
