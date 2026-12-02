package dev.alinedbank.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Ends a customer's session at Keycloak from the server: the BFF posts the customer's refresh token
 * with its own client credentials to Keycloak's logout endpoint. The browser is answered 204 and is
 * never sent to Keycloak.
 */
final class KeycloakLogout {

  /** Where failures are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(KeycloakLogout.class);

  /** The client. */
  private final RestClient client;

  /** Keycloak's logout endpoint. */
  private final String endSessionUri;

  /** The BFF's client id. */
  private final String clientId;

  /** The BFF's client secret. */
  private final String clientSecret;

  /**
   * Creates the logout.
   *
   * @param client the client
   * @param endSessionUri Keycloak's logout endpoint
   * @param clientId the BFF's client id
   * @param clientSecret the BFF's client secret
   */
  KeycloakLogout(RestClient client, String endSessionUri, String clientId, String clientSecret) {
    this.client = client;
    this.endSessionUri = endSessionUri;
    this.clientId = clientId;
    this.clientSecret = clientSecret;
  }

  /**
   * Ends the Keycloak session a refresh token belongs to. A failure is logged and ignored: the BFF
   * session ends anyway, and Keycloak's own session expires on its idle timeout.
   *
   * @param refreshToken the customer's refresh token
   */
  void endSession(String refreshToken) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("client_id", clientId);
    form.add("client_secret", clientSecret);
    form.add("refresh_token", refreshToken);
    try {
      client
          .post()
          .uri(endSessionUri)
          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
          .body(form)
          .retrieve()
          .toBodilessEntity();
    } catch (RestClientException failure) {
      LOG.warn("Keycloak did not end the session; it will expire on its own", failure);
    }
  }
}
