package dev.alinedbank.gateway;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Signing out also ends the customer's session at Keycloak, with the BFF's own credentials and the
 * customer's refresh token; Keycloak being unreachable does not stop the BFF from signing out.
 */
class KeycloakLogoutTest {

  private final RestClient.Builder builder = RestClient.builder();
  private final MockRestServiceServer keycloak = MockRestServiceServer.bindTo(builder).build();
  private final KeycloakLogout logout =
      new KeycloakLogout(builder.build(), "http://keycloak.test/logout", "bff", "bff-secret");

  @Test
  void endsTheKeycloakSessionWithTheRefreshToken() {
    keycloak
        .expect(requestTo("http://keycloak.test/logout"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
        .andExpect(
            content()
                .formDataContains(
                    java.util.Map.of(
                        "client_id",
                        "bff",
                        "client_secret",
                        "bff-secret",
                        "refresh_token",
                        "refresh-1")))
        .andRespond(withNoContent());

    logout.endSession("refresh-1");

    keycloak.verify();
  }

  @Test
  void anUnreachableKeycloakDoesNotStopTheSignOut() {
    keycloak.expect(requestTo("http://keycloak.test/logout")).andRespond(withServerError());

    assertThatCode(() -> logout.endSession("refresh-1")).doesNotThrowAnyException();
  }
}
