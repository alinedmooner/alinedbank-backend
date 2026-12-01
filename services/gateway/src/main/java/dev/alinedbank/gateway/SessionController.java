package dev.alinedbank.gateway;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/session}: who is signed in, from their ID token, and the idle timeout the
 * front-end enforces. Answered by the BFF itself; it never reaches a service.
 *
 * <p>Until customer-service owns customers, the details come from Keycloak user attributes mapped
 * into the token ({@code customer_id}, {@code market}, {@code customer_status}, {@code locale}). A
 * customer who just registered has none of them yet: their id is their Keycloak subject and their
 * status {@code PENDING_KYC}, as the front-end's conventions say.
 */
@RestController
class SessionController {

  /** The idle timeout. */
  private final GatewayProperties properties;

  /**
   * Creates the controller.
   *
   * @param properties the idle timeout
   */
  SessionController(GatewayProperties properties) {
    this.properties = properties;
  }

  /**
   * Describes the session.
   *
   * @param user the signed-in customer
   * @return the session
   */
  @GetMapping("/api/v1/session")
  SessionView session(@AuthenticationPrincipal OidcUser user) {
    return new SessionView(
        new CustomerView(
            or(user.getClaimAsString("customer_id"), or(user.getSubject(), "")),
            or(user.getGivenName(), or(user.getPreferredUsername(), "")),
            or(user.getClaimAsString("market"), "ES"),
            or(user.getClaimAsString("customer_status"), "PENDING_KYC"),
            or(user.getClaimAsString("locale"), "es-ES")),
        properties.idleTimeout().toSeconds());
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
