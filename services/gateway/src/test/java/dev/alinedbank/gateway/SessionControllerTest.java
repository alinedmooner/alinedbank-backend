package dev.alinedbank.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/** The session falls back on the username to greet a customer who gave no first name. */
class SessionControllerTest {

  @Test
  void greetsByUsernameWithoutAFirstName() {
    SessionController controller =
        new SessionController(
            new GatewayProperties(
                Duration.ofMinutes(5),
                new GatewayProperties.Oidc("http://issuer", "http://issuer/logout")),
            (authentication, request) -> java.util.Optional.empty());
    OidcIdToken token =
        new OidcIdToken(
            "id-token",
            Instant.now(),
            Instant.now().plusSeconds(60),
            Map.of("sub", "kc-1", "preferred_username", "ana@example.test", "market", "MX"));

    SessionController.SessionView session =
        controller.session(
            new DefaultOidcUser(List.of(), token),
            new org.springframework.security.authentication.TestingAuthenticationToken(
                "kc-1", "n/a"),
            new org.springframework.mock.web.MockHttpServletRequest());

    assertThat(session.customer().displayName()).isEqualTo("ana@example.test");
    assertThat(session.customer().market()).isEqualTo("MX");
    assertThat(session.idleTimeoutSeconds()).isEqualTo(300);
  }
}
