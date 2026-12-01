package dev.alinedbank.platform.security;

import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

/**
 * Builds {@link RestClient}s for calling other services with this service's own identity: every
 * request carries a client-credentials access token for a registration under {@code
 * spring.security.oauth2.client.registration.<id>}. The token is fetched once and reused until it
 * expires.
 *
 * <p>Use the registration's {@code scope} to ask for exactly the scopes the callee requires, for
 * example {@code ledger:post}.
 */
public final class ServiceRestClients {

  /** Obtains and caches client-credentials tokens. */
  private final OAuth2AuthorizedClientManager authorizedClients;

  /** Creates a fresh builder, with the application's customizations when there are any. */
  private final Supplier<RestClient.Builder> builders;

  /**
   * Creates the factory.
   *
   * @param authorizedClients obtains and caches client-credentials tokens
   * @param builders creates a fresh {@code RestClient.Builder} per client
   */
  ServiceRestClients(
      OAuth2AuthorizedClientManager authorizedClients, Supplier<RestClient.Builder> builders) {
    this.authorizedClients = authorizedClients;
    this.builders = builders;
  }

  /**
   * Builds a client for another service.
   *
   * @param registrationId the client registration whose token to send
   * @param baseUrl the other service's base URL
   * @return the client
   */
  public RestClient forRegistration(String registrationId, String baseUrl) {
    OAuth2ClientHttpRequestInterceptor tokens =
        new OAuth2ClientHttpRequestInterceptor(authorizedClients);
    tokens.setClientRegistrationIdResolver(request -> registrationId);
    // The token belongs to this service, not to the end user of the current request.
    tokens.setPrincipalResolver(request ->
        UsernamePasswordAuthenticationToken.unauthenticated("service:" + registrationId, ""));
    return builders.get().baseUrl(baseUrl).requestInterceptor(tokens).build();
  }
}
