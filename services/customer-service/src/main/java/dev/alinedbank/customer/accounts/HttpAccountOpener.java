package dev.alinedbank.customer.accounts;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * account-service's internal API, with this service's token ({@code accounts:open}). The
 * Idempotency-Key is derived from the customer and the product, so a repeated submission reaches
 * the account the first one opened.
 */
public class HttpAccountOpener implements AccountOpener {

  /** The client, with account-service's base URL and this service's token. */
  private final RestClient client;

  /**
   * Creates the client.
   *
   * @param client a client with account-service's base URL and this service's token
   */
  public HttpAccountOpener(RestClient client) {
    this.client = client;
  }

  @Override
  public void openFirstAccount(UUID customer, String productCode) {
    UUID key =
        UUID.nameUUIDFromBytes(
            ("onboarding:" + customer + ":" + productCode).getBytes(StandardCharsets.UTF_8));
    try {
      client
          .post()
          .uri("/internal/v1/accounts")
          .header("Idempotency-Key", key.toString())
          .contentType(MediaType.APPLICATION_JSON)
          .body(new OpenAccount(customer, productCode))
          .retrieve()
          .toBodilessEntity();
    } catch (HttpClientErrorException refused) {
      throw new IllegalStateException("account-service refused to open an account", refused);
    } catch (RestClientException failure) {
      DomainException unavailable =
          new DomainException(
              ErrorCategory.UNAVAILABLE,
              "accounts_unavailable",
              "Your account could not be opened right now; submit again in a moment");
      unavailable.initCause(failure);
      throw unavailable;
    }
  }

  /**
   * account-service's request.
   *
   * @param customerId the customer
   * @param productCode the product
   */
  record OpenAccount(UUID customerId, String productCode) {}
}
