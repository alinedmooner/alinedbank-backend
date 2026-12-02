package dev.alinedbank.gateway;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Reads {@code GET /api/v1/customers/me} from customer-service with the customer's access token. A
 * customer-service that fails gives nothing: the session then falls back on the ID token.
 */
final class HttpCustomerProfiles implements CustomerProfiles {

  /** Where failures are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(HttpCustomerProfiles.class);

  /** customer-service. */
  private final RestClient client;

  /**
   * Creates the reader.
   *
   * @param client a client with customer-service's base URL
   */
  HttpCustomerProfiles(RestClient client) {
    this.client = client;
  }

  @Override
  public Optional<CustomerProfile> profileOf(String accessToken) {
    try {
      return Optional.ofNullable(
          client
              .get()
              .uri("/api/v1/customers/me")
              .headers(headers -> headers.setBearerAuth(accessToken))
              .retrieve()
              .body(CustomerProfile.class));
    } catch (RestClientException failure) {
      LOG.warn("customer-service did not describe the customer; using the ID token", failure);
      return Optional.empty();
    }
  }
}
