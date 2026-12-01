package dev.alinedbank.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.web.authentication.logout.LogoutHandler;

/**
 * On sign-out, ends the customer's Keycloak session with their refresh token and forgets their
 * tokens, before Spring Security ends the BFF session.
 */
final class SignOut implements LogoutHandler {

  /** The client registration the customer signed in with. */
  static final String REGISTRATION = "keycloak";

  /** Where the customer's tokens are kept. */
  private final OAuth2AuthorizedClientRepository authorizedClients;

  /** Ends Keycloak sessions. */
  private final KeycloakLogout keycloak;

  /**
   * Creates the handler.
   *
   * @param authorizedClients where the customer's tokens are kept
   * @param keycloak ends Keycloak sessions
   */
  SignOut(OAuth2AuthorizedClientRepository authorizedClients, KeycloakLogout keycloak) {
    this.authorizedClients = authorizedClients;
    this.keycloak = keycloak;
  }

  @Override
  public void logout(
      HttpServletRequest request,
      HttpServletResponse response,
      @Nullable Authentication authentication) {
    if (authentication == null) {
      return;
    }
    OAuth2AuthorizedClient client =
        authorizedClients.loadAuthorizedClient(REGISTRATION, authentication, request);
    if (client == null) {
      return;
    }
    OAuth2RefreshToken refreshToken = client.getRefreshToken();
    if (refreshToken != null) {
      keycloak.endSession(refreshToken.getTokenValue());
    }
    authorizedClients.removeAuthorizedClient(REGISTRATION, authentication, request, response);
  }
}
