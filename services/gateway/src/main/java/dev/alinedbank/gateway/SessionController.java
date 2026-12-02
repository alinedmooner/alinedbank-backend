package dev.alinedbank.gateway;

import dev.alinedbank.gateway.CustomerProfiles.CustomerProfile;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/session}: who is signed in and the idle timeout the front-end enforces.
 * Answered by the BFF itself.
 *
 * <p>The customer's id is always the token's ({@code customer_id}, else the subject: ADR 0017). The
 * rest of who they are comes from customer-service ({@code GET /api/v1/customers/me}, with their
 * token): their status, market and name follow onboarding. When customer-service gives nothing, the
 * ID token stands in: a customer who just registered has no attributes yet, so their id is their
 * Keycloak subject and their status {@code PENDING_KYC}, as the front-end's conventions say.
 */
@RestController
class SessionController {

  /** The idle timeout. */
  private final GatewayProperties properties;

  /** customer-service. */
  private final CustomerProfiles profiles;

  /**
   * Creates the controller.
   *
   * @param properties the idle timeout
   * @param profiles customer-service
   */
  SessionController(GatewayProperties properties, CustomerProfiles profiles) {
    this.properties = properties;
    this.profiles = profiles;
  }

  /**
   * Describes the session.
   *
   * @param user the signed-in customer
   * @param client their tokens, to ask customer-service as them
   * @return the session
   */
  @GetMapping("/api/v1/session")
  SessionView session(
      @AuthenticationPrincipal OidcUser user,
      @RegisteredOAuth2AuthorizedClient(SignOut.REGISTRATION)
          @Nullable OAuth2AuthorizedClient client) {
    Optional<CustomerProfile> profile =
        client == null
            ? Optional.empty()
            : profiles.profileOf(client.getAccessToken().getTokenValue());
    String id = or(user.getClaimAsString("customer_id"), or(user.getSubject(), ""));
    CustomerView customer =
        profile
            .map(known ->
                new CustomerView(
                    id, known.displayName(), known.market(), known.status(), known.locale()))
            .orElseGet(() ->
                new CustomerView(
                    id,
                    or(user.getGivenName(), or(user.getPreferredUsername(), "")),
                    or(user.getClaimAsString("market"), "ES"),
                    or(user.getClaimAsString("customer_status"), "PENDING_KYC"),
                    or(user.getClaimAsString("locale"), "es-ES")));
    return new SessionView(customer, properties.idleTimeout().toSeconds());
  }

  /**
   * Returns a value, or a fallback when it is absent.
   *
   * @param value the value
   * @param fallback the fallback
   * @return the value if present
   */
  private static String or(@Nullable String value, String fallback) {
    return value == null || value.isBlank() ? fallback : value;
  }

  /**
   * The session, as the front-end's {@code Session} schema describes it.
   *
   * @param customer who is signed in
   * @param idleTimeoutSeconds inactivity after which the session ends
   */
  record SessionView(CustomerView customer, long idleTimeoutSeconds) {}

  /**
   * Who is signed in, as the front-end's {@code SessionCustomer} schema describes it.
   *
   * @param id the customer's identifier
   * @param displayName the name to greet them with
   * @param market {@code ES} or {@code MX}
   * @param status {@code PENDING_KYC}, {@code UNDER_REVIEW}, {@code ACTIVE}, {@code RESTRICTED} or
   *     {@code CLOSED}
   * @param locale their preferred BCP 47 locale
   */
  record CustomerView(String id, String displayName, String market, String status, String locale) {}
}
