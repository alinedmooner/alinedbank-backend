package dev.alinedbank.platform.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Reads the authorization claims Keycloak puts in its tokens: {@code scope} (space-separated) and
 * {@code realm_access.roles}.
 */
final class TokenClaims {

  /** Claim with the granted scopes, separated by spaces. */
  private static final String SCOPE = "scope";

  /** Claim Keycloak uses for realm-level access. */
  private static final String REALM_ACCESS = "realm_access";

  /** Key of the role list inside {@code realm_access}. */
  private static final String ROLES = "roles";

  /** Not instantiable. */
  private TokenClaims() {}

  /**
   * Returns the granted scopes.
   *
   * @param jwt the token
   * @return the scopes, empty if the claim is missing
   */
  static Set<String> scopes(Jwt jwt) {
    String scope = jwt.getClaimAsString(SCOPE);
    if (scope == null || scope.isBlank()) {
      return Set.of();
    }
    return Set.of(scope.trim().split("\\s+"));
  }

  /**
   * Returns the realm roles.
   *
   * @param jwt the token
   * @return the roles, empty if the claim is missing or malformed
   */
  static Set<String> realmRoles(Jwt jwt) {
    Map<String, Object> realmAccess = jwt.getClaimAsMap(REALM_ACCESS);
    if (realmAccess == null || !(realmAccess.get(ROLES) instanceof Collection<?> roles)) {
      return Set.of();
    }
    return roles.stream().map(String::valueOf).collect(Collectors.toUnmodifiableSet());
  }

  /**
   * Returns the authority names of a token: {@code SCOPE_<scope>} and {@code ROLE_<role>}.
   *
   * @param jwt the token
   * @return the authority names
   */
  static List<String> authorities(Jwt jwt) {
    return Stream.concat(
            scopes(jwt).stream().map(scope -> "SCOPE_" + scope),
            realmRoles(jwt).stream().map(role -> "ROLE_" + role))
        .sorted()
        .toList();
  }
}
