package dev.alinedbank.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.error.DomainException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.web.context.request.ServletWebRequest;

/** How Keycloak's claims become authorities and a principal, including malformed tokens. */
class TokenClaimsTest {

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void scopesAndRealmRolesBecomeAuthorities() {
    Jwt jwt =
        jwt(claims ->
            claims
                .claim("scope", " accounts:read  payments:write ")
                .claim("realm_access", Map.of("roles", List.of("customer"))));

    assertThat(new PlatformJwtAuthenticationConverter().convert(jwt).getAuthorities())
        .extracting(GrantedAuthority::getAuthority)
        .containsExactly("ROLE_customer", "SCOPE_accounts:read", "SCOPE_payments:write");
  }

  @Test
  void missingOrMalformedClaimsGiveNoAuthorities() {
    assertThat(TokenClaims.authorities(jwt(claims -> {}))).isEmpty();
    assertThat(TokenClaims.scopes(jwt(claims -> claims.claim("scope", "  ")))).isEmpty();
    assertThat(TokenClaims.realmRoles(jwt(claims -> claims.claim("realm_access", Map.of()))))
        .isEmpty();
    assertThat(
            TokenClaims.realmRoles(
                jwt(claims -> claims.claim("realm_access", Map.of("roles", "admin")))))
        .isEmpty();
  }

  @Test
  void aTokenWithoutSubjectAuthenticatesNobody() {
    Jwt anonymous = jwt(claims -> claims.claims(all -> all.remove("sub")));
    Jwt blank = jwt(claims -> claims.subject(" "));

    for (Jwt token : List.of(anonymous, blank)) {
      assertThatThrownBy(() -> new PlatformJwtAuthenticationConverter().convert(token))
          .isInstanceOf(InvalidBearerTokenException.class);
    }
  }

  @Test
  void thePrincipalKnowsItsScopesAndWhetherItIsACustomer() {
    CurrentPrincipal customer =
        CurrentPrincipal.from(
            jwt(claims -> claims.claim("customer_id", "cus_1").claim("scope", "accounts:read")));
    CurrentPrincipal service = CurrentPrincipal.from(jwt(claims -> claims.claim("scope", "x")));

    assertThat(customer.isService()).isFalse();
    assertThat(customer.hasScope("accounts:read")).isTrue();
    assertThat(customer.hasScope("payments:write")).isFalse();
    assertThat(service.isService()).isTrue();
    assertThatThrownBy(service::requireCustomerId)
        .isInstanceOf(DomainException.class)
        .hasFieldOrPropertyWithValue("code", "customer_required");
  }

  @Test
  void aControllerOutsideATokenSessionGetsA401() throws NoSuchMethodException {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken("someone", "password"));
    MethodParameter parameter =
        new MethodParameter(
            SecuredController.class.getDeclaredMethod("me", CurrentPrincipal.class), 0);
    ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest());

    assertThatThrownBy(() ->
            new CurrentPrincipalArgumentResolver().resolveArgument(parameter, null, request, null))
        .isInstanceOf(DomainException.class)
        .hasFieldOrPropertyWithValue("code", "unauthenticated");
  }

  private static Jwt jwt(Consumer<Jwt.Builder> changes) {
    Jwt.Builder builder =
        Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("user-1")
            .issuedAt(Instant.parse("2026-12-01T09:00:00Z"))
            .expiresAt(Instant.parse("2026-12-01T09:05:00Z"));
    changes.accept(builder);
    return builder.build();
  }
}
