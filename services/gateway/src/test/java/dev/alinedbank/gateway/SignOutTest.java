package dev.alinedbank.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;

import java.time.Instant;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Signing out ends the Keycloak session when the customer has a refresh token, and always forgets
 * the customer's tokens; with nobody signed in, or no tokens, there is nothing to do.
 */
class SignOutTest {

  private final RestClient.Builder builder = RestClient.builder();
  private final MockRestServiceServer keycloak = MockRestServiceServer.bindTo(builder).build();
  private final HttpSessionOAuth2AuthorizedClientRepository repository =
      new HttpSessionOAuth2AuthorizedClientRepository();
  private final SignOut signOut =
      new SignOut(
          repository,
          new KeycloakLogout(builder.build(), "http://keycloak.test/logout", "bff", "secret"));
  private final MockHttpServletRequest request = new MockHttpServletRequest();
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final TestingAuthenticationToken ana = new TestingAuthenticationToken("ana", "n/a");

  @Test
  void endsTheKeycloakSessionAndForgetsTheTokens() {
    repository.saveAuthorizedClient(
        client(new OAuth2RefreshToken("refresh-1", Instant.now())), ana, request, response);
    keycloak
        .expect(requestTo("http://keycloak.test/logout"))
        .andExpect(content().formDataContains(Map.of("refresh_token", "refresh-1")))
        .andRespond(withNoContent());

    signOut.logout(request, response, ana);

    keycloak.verify();
    assertThat(repository.<OAuth2AuthorizedClient>loadAuthorizedClient("keycloak", ana, request))
        .isNull();
  }

  @Test
  void withoutARefreshTokenOnlyTheTokensAreForgotten() {
    repository.saveAuthorizedClient(client(null), ana, request, response);

    signOut.logout(request, response, ana);

    keycloak.verify();
    assertThat(repository.<OAuth2AuthorizedClient>loadAuthorizedClient("keycloak", ana, request))
        .isNull();
  }

  @Test
  void withNobodyOrNoTokensThereIsNothingToDo() {
    signOut.logout(request, response, null);
    signOut.logout(request, response, ana);

    keycloak.verify();
  }

  private static OAuth2AuthorizedClient client(@Nullable OAuth2RefreshToken refreshToken) {
    ClientRegistration registration =
        ClientRegistration.withRegistrationId("keycloak")
            .clientId("bff")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
            .authorizationUri("http://keycloak.test/auth")
            .tokenUri("http://keycloak.test/token")
            .build();
    return new OAuth2AuthorizedClient(
        registration,
        "ana",
        new OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            "access",
            Instant.now(),
            Instant.now().plusSeconds(60)),
        refreshToken);
  }
}
