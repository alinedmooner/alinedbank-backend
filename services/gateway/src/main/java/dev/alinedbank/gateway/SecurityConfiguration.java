package dev.alinedbank.gateway;

import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.web.client.RestClient;

/**
 * The BFF's security, as the front-end's conventions describe it ({@code contracts/conventions.md},
 * "Transport and session").
 */
@Configuration
class SecurityConfiguration {

  /** Creates the configuration. */
  SecurityConfiguration() {}

  /**
   * The filter chain. Browser navigation without a session goes to sign-in; API requests without a
   * session get 401 problem details. Unsafe requests need the {@code X-XSRF-TOKEN} header that
   * echoes the readable {@code XSRF-TOKEN} cookie.
   *
   * @param http the builder
   * @param registrations the client registrations
   * @param signOut what happens on sign-out besides ending the session
   * @param tracer the current trace, for problem details
   * @return the chain
   * @throws Exception if the builder fails
   */
  @Bean
  SecurityFilterChain bffSecurity(
      HttpSecurity http,
      ClientRegistrationRepository registrations,
      SignOut signOut,
      ObjectProvider<Tracer> tracer)
      throws Exception {
    return http.authorizeHttpRequests(requests ->
            requests
                .requestMatchers(
                    "/actuator/health/**", "/actuator/info", "/actuator/prometheus", "/error")
                .permitAll()
                .anyRequest()
                .authenticated())
        .oauth2Login(login ->
            login
                .authorizationEndpoint(endpoint ->
                    endpoint.authorizationRequestResolver(new SignInRequests(registrations)))
                .defaultSuccessUrl("/", true))
        .oauth2Client(Customizer.withDefaults())
        .csrf(csrf -> csrf.spa())
        .exceptionHandling(handling ->
            handling.defaultAuthenticationEntryPointFor(
                new ProblemEntryPoint(tracer),
                PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
        .logout(logout ->
            logout
                .logoutUrl("/logout")
                .addLogoutHandler(signOut)
                .logoutSuccessHandler(
                    new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
        .build();
  }

  /**
   * The {@code SESSION} cookie as the front-end's conventions require: {@code HttpOnly}, {@code
   * Secure} and {@code SameSite=Strict} on the whole site. Browsers keep {@code Secure} cookies on
   * {@code http://localhost}, which is a secure context.
   *
   * @return Spring Session's cookie serializer
   */
  @Bean
  CookieSerializer sessionCookie() {
    DefaultCookieSerializer cookie = new DefaultCookieSerializer();
    cookie.setCookieName("SESSION");
    cookie.setCookiePath("/");
    cookie.setUseHttpOnlyCookie(true);
    cookie.setUseSecureCookie(true);
    cookie.setSameSite("Strict");
    return cookie;
  }

  /**
   * Validates ID tokens: signature, timestamps, audience and nonce as OpenID Connect requires, and
   * the issuer as browsers see Keycloak. The client registration has no issuer URI, because the BFF
   * reaches Keycloak at another address than browsers do, so the issuer is checked here.
   *
   * @param properties the expected issuer
   * @return the decoder factory
   */
  @Bean
  JwtDecoderFactory<ClientRegistration> idTokenDecoderFactory(GatewayProperties properties) {
    OidcIdTokenDecoderFactory factory = new OidcIdTokenDecoderFactory();
    factory.setJwtValidatorFactory(registration ->
        new DelegatingOAuth2TokenValidator<>(
            new OidcIdTokenValidator(registration),
            new JwtIssuerValidator(properties.oidc().issuer())));
    return factory;
  }

  /**
   * customer-service, asked with the customer's token for who they are.
   *
   * @param properties where customer-service is
   * @param builder builds the client, with the platform's timeouts
   * @return the reader
   */
  @Bean
  CustomerProfiles customerProfiles(GatewayProperties properties, RestClient.Builder builder) {
    return new HttpCustomerProfiles(builder.baseUrl(properties.customerServiceUrl()).build());
  }

  /**
   * The sign-out handler, with Keycloak's logout endpoint and the BFF's credentials.
   *
   * @param authorizedClients where the customer's tokens are kept
   * @param registrations the client registrations
   * @param properties Keycloak's logout endpoint
   * @param builder builds the client, with the platform's timeouts
   * @return the handler
   */
  @Bean
  SignOut signOut(
      OAuth2AuthorizedClientRepository authorizedClients,
      ClientRegistrationRepository registrations,
      GatewayProperties properties,
      RestClient.Builder builder) {
    ClientRegistration keycloak = registrations.findByRegistrationId(SignOut.REGISTRATION);
    if (keycloak == null) {
      throw new IllegalStateException(
          "The BFF needs the client registration " + SignOut.REGISTRATION);
    }
    return new SignOut(
        authorizedClients,
        new KeycloakLogout(
            builder.build(),
            properties.oidc().endSessionUri(),
            keycloak.getClientId(),
            keycloak.getClientSecret()));
  }
}
