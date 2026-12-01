package dev.alinedbank.platform.security;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Who is calling: a customer, through the BFF, or another service with its own token.
 *
 * <p>Ownership checks compare {@link #requireCustomerId()} with the owner of the resource; this is
 * the defence against broken access control, the first risk of the OWASP Top 10.
 *
 * @param subject the token's subject: the user id, or {@code service-account-<client>}
 * @param customerId the customer the user is, from the {@code customer_id} claim; {@code null} for
 *     services
 * @param scopes the OAuth scopes granted to the token
 * @param roles the realm roles of the user or service account
 */
public record CurrentPrincipal(
    String subject, @Nullable String customerId, Set<String> scopes, Set<String> roles) {

  /** Claim that carries the customer id in tokens issued to customers. */
  static final String CUSTOMER_ID_CLAIM = "customer_id";

  /**
   * Copies the collections.
   *
   * @param subject the token's subject
   * @param customerId the customer id, if the caller is a customer
   * @param scopes the granted scopes
   * @param roles the realm roles
   */
  public CurrentPrincipal {
    scopes = Set.copyOf(scopes);
    roles = Set.copyOf(roles);
  }

  /**
   * Reads the caller from a validated token.
   *
   * @param jwt the token
   * @return the principal
   */
  public static CurrentPrincipal from(Jwt jwt) {
    String subject = jwt.getSubject();
    return new CurrentPrincipal(
        subject == null ? "" : subject,
        jwt.getClaimAsString(CUSTOMER_ID_CLAIM),
        TokenClaims.scopes(jwt),
        TokenClaims.realmRoles(jwt));
  }

  /**
   * Tells whether the caller is a service rather than a customer.
   *
   * @return {@code true} when the token carries no customer id
   */
  public boolean isService() {
    return customerId == null;
  }

  /**
   * Returns the customer the caller is, for operations only customers may perform.
   *
   * @return the customer id
   * @throws DomainException with category {@link ErrorCategory#FORBIDDEN} and code {@code
   *     customer_required} if the caller is a service
   */
  public String requireCustomerId() {
    if (customerId == null) {
      throw new DomainException(
          ErrorCategory.FORBIDDEN,
          "customer_required",
          "This operation is only available to customers");
    }
    return customerId;
  }

  /**
   * Tells whether a scope was granted.
   *
   * @param scope the scope, for example {@code ledger:post}
   * @return {@code true} if the token carries it
   */
  public boolean hasScope(String scope) {
    return scopes.contains(scope);
  }
}
