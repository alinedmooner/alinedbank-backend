package dev.alinedbank.payment.adapter.out.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.OwnedAccount;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Accounts looked up in account-service, by number or by id: found, unknown, or account-service
 * down.
 */
class HttpAccountDirectoryTest {

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://accounts.test");
  private final MockRestServiceServer accounts = MockRestServiceServer.bindTo(builder).build();
  private final HttpAccountDirectory directory = new HttpAccountDirectory(builder.build());

  @Test
  void findsAnAccountByItsNumber() {
    UUID id = UUID.randomUUID();
    UUID ledgerAccount = UUID.randomUUID();
    accounts
        .expect(
            requestTo(
                "http://accounts.test/internal/v1/accounts?identifier=ES8099990001450000000001"))
        .andRespond(
            withSuccess(
                """
                {"id": "%s", "ledgerAccountId": "%s", "currency": "EUR", "status": "ACTIVE"}
                """
                    .formatted(id, ledgerAccount),
                MediaType.APPLICATION_JSON));

    assertThat(directory.findByNumber("ES8099990001450000000001"))
        .contains(new CreditedAccount(id, ledgerAccount, Currency.getInstance("EUR"), "ACTIVE"));
  }

  @Test
  void anUnknownNumberIsEmptyAndAFailureIsUnavailable() {
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts?identifier=ES00"))
        .andRespond(withResourceNotFound());
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts?identifier=ES01"))
        .andRespond(withServerError());

    assertThat(directory.findByNumber("ES00")).isEmpty();
    assertThatThrownBy(() -> directory.findByNumber("ES01"))
        .hasFieldOrPropertyWithValue("code", "accounts_unavailable");
  }

  @Test
  void findsAnAccountAndItsOwnerById() {
    UUID id = UUID.randomUUID();
    UUID customer = UUID.randomUUID();
    UUID ledgerAccount = UUID.randomUUID();
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts/" + id))
        .andRespond(
            withSuccess(
                """
                {"id": "%s", "customerId": "%s", "ledgerAccountId": "%s", "currency": "MXN",
                 "status": "ACTIVE"}
                """
                    .formatted(id, customer, ledgerAccount),
                MediaType.APPLICATION_JSON));
    UUID unknown = UUID.randomUUID();
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts/" + unknown))
        .andRespond(withResourceNotFound());
    UUID failing = UUID.randomUUID();
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts/" + failing))
        .andRespond(withServerError());

    assertThat(directory.findById(id))
        .contains(
            new OwnedAccount(id, customer, ledgerAccount, Currency.getInstance("MXN"), "ACTIVE"));
    assertThat(directory.findById(unknown)).isEmpty();
    assertThatThrownBy(() -> directory.findById(failing))
        .hasFieldOrPropertyWithValue("code", "accounts_unavailable");
  }
}
