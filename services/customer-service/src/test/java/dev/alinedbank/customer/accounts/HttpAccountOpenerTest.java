package dev.alinedbank.customer.accounts;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Opening a customer's first account in account-service, with an Idempotency-Key derived from the
 * customer and the product, so a repeated submission opens it once.
 */
class HttpAccountOpenerTest {

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://accounts.test");
  private final MockRestServiceServer accounts = MockRestServiceServer.bindTo(builder).build();
  private final HttpAccountOpener opener = new HttpAccountOpener(builder.build());

  @Test
  void opensTheAccountWithADerivedKey() {
    UUID customer = UUID.randomUUID();
    String key =
        UUID.nameUUIDFromBytes(
                ("onboarding:" + customer + ":ES_CURRENT").getBytes(StandardCharsets.UTF_8))
            .toString();
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Idempotency-Key", key))
        .andExpect(jsonPath("$.customerId").value(customer.toString()))
        .andExpect(jsonPath("$.productCode").value("ES_CURRENT"))
        .andRespond(withStatus(HttpStatus.CREATED));

    opener.openFirstAccount(customer, "ES_CURRENT");

    accounts.verify();
  }

  @Test
  void aFailingAccountServiceIsUnavailable() {
    accounts
        .expect(requestTo("http://accounts.test/internal/v1/accounts"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> opener.openFirstAccount(UUID.randomUUID(), "ES_CURRENT"))
        .hasFieldOrPropertyWithValue("code", "accounts_unavailable");
  }
}
