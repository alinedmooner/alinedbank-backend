package dev.alinedbank.gateway;

import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

/**
 * Builds the authorization requests that start sign-in at {@code /oauth2/authorization/keycloak}:
 * always with PKCE, although the BFF is a confidential client, and with {@code prompt=create} when
 * the front-end asks to register, so Keycloak shows its sign-up page.
 */
final class SignInRequests implements OAuth2AuthorizationRequestResolver {

  /** Query parameter value with which the front-end asks for registration. */
  private static final String CREATE = "create";

  /** Resolves sign-in requests. */
  private final DefaultOAuth2AuthorizationRequestResolver signIn;

  /** Resolves registration requests. */
  private final DefaultOAuth2AuthorizationRequestResolver signUp;

  /**
   * Creates the resolver.
   *
   * @param registrations the client registrations
   */
  SignInRequests(ClientRegistrationRepository registrations) {
    signIn = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
    signIn.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
    signUp = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
    signUp.setAuthorizationRequestCustomizer(
        OAuth2AuthorizationRequestCustomizers.withPkce()
            .andThen(
                builder -> builder.additionalParameters(params -> params.put("prompt", CREATE))));
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
    return resolverFor(request).resolve(request);
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest resolve(
      HttpServletRequest request, String clientRegistrationId) {
    return resolverFor(request).resolve(request, clientRegistrationId);
  }

  /**
   * Chooses between sign-in and registration.
   *
   * @param request the browser's request
   * @return the resolver for it
   */
  private DefaultOAuth2AuthorizationRequestResolver resolverFor(HttpServletRequest request) {
    return CREATE.equals(request.getParameter("prompt")) ? signUp : signIn;
  }
}
