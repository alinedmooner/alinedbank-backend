package dev.alinedbank.platform.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Turns a validated token into an authentication whose authorities are its scopes ({@code
 * SCOPE_ledger:post}) and its Keycloak realm roles ({@code ROLE_customer}), so endpoints can use
 * {@code hasAuthority('SCOPE_…')} and {@code hasRole('…')}.
 */
final class PlatformJwtAuthenticationConverter
    implements Converter<Jwt, AbstractAuthenticationToken> {

  /** Creates the converter. */
  PlatformJwtAuthenticationConverter() {}

  @Override
  public AbstractAuthenticationToken convert(Jwt jwt) {
    String subject = jwt.getSubject();
    if (subject == null || subject.isBlank()) {
      // A token that names nobody cannot authenticate anybody.
      throw new InvalidBearerTokenException("The token has no subject");
    }
    return new JwtAuthenticationToken(
        jwt,
        TokenClaims.authorities(jwt).stream().map(SimpleGrantedAuthority::new).toList(),
        subject);
  }
}
