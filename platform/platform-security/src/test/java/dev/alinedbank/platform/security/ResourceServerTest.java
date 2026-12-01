package dev.alinedbank.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.web.PlatformWebAutoConfiguration;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Every service is an OAuth 2.1 resource server: it accepts only signed tokens from its issuer and
 * for its audience, and answers authentication and authorization failures with problem details.
 */
@WebMvcTest(SecuredController.class)
@ImportAutoConfiguration({
  PlatformWebAutoConfiguration.class,
  PlatformSecurityAutoConfiguration.class
})
class ResourceServerTest {

  @Autowired MockMvcTester mvc;

  @DynamicPropertySource
  static void resourceServer(DynamicPropertyRegistry registry) {
    registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", TestTokens::jwkSetUri);
    registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> TestTokens.ISSUER);
    registry.add("spring.security.oauth2.resourceserver.jwt.audiences", () -> TestTokens.AUDIENCE);
  }

  @Test
  void aRequestWithoutATokenIsA401Problem() {
    assertThat(mvc.get().uri("/test/me"))
        .hasStatus(401)
        .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unauthenticated");
  }

  @Test
  void probesAndMetricsNeedNoToken() {
    // Kubernetes probes and the Prometheus scraper carry no token; the management port they use
    // is never published, so the network protects it. Here the endpoints are absent (404), but
    // security lets the requests through.
    for (String endpoint :
        new String[] {"/actuator/health/readiness", "/actuator/info", "/actuator/prometheus"}) {
      assertThat(mvc.get().uri(endpoint).exchange().getResponse().getStatus())
          .as(endpoint)
          .isNotEqualTo(401);
    }
  }

  @Test
  void aValidCustomerTokenReachesTheControllerAsTheCurrentPrincipal() {
    assertThat(call("/test/me", TestTokens.customer("cus_42", "accounts:read")))
        .hasStatusOk()
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.subject").isEqualTo("user-cus_42");
          assertThat(body).extractingPath("$.customerId").isEqualTo("cus_42");
          assertThat(body).extractingPath("$.scopes").asArray().containsExactly("accounts:read");
          assertThat(body).extractingPath("$.roles").asArray().containsExactly("customer");
        });
  }

  @Test
  void tokensForAnotherAudienceOrIssuerOrExpiredAreRejected() {
    String otherAudience = TestTokens.sign(claims -> claims.audience("payment-service"));
    String otherIssuer = TestTokens.sign(claims -> claims.issuer("https://evil.example"));
    String expired =
        TestTokens.sign(
            claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(120))));

    for (String token : new String[] {otherAudience, otherIssuer, expired, "not-a-jwt"}) {
      assertThat(call("/test/me", token))
          .hasStatus(401)
          .bodyJson()
          .extractingPath("$.code")
          .isEqualTo("unauthenticated");
    }
  }

  @Test
  void aServiceWithTheRequiredScopeIsAllowed() {
    assertThat(postAs(TestTokens.service("payment-service", "ledger:post")))
        .hasStatusOk()
        .bodyJson()
        .satisfies(body -> {
          assertThat(body).extractingPath("$.caller").isEqualTo("service-account-payment-service");
          assertThat(body).extractingPath("$.service").isEqualTo(true);
        });
  }

  @Test
  void aCallerWithoutTheRequiredScopeIsA403Problem() {
    assertThat(postAs(TestTokens.service("account-service", "ledger:read")))
        .hasStatus(403)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("forbidden");
    assertThat(postAs(TestTokens.customer("cus_42", "ledger:post"))).hasStatusOk();
  }

  @Test
  void aServiceTokenHasNoCustomer() {
    assertThat(call("/test/me", TestTokens.service("payment-service", "accounts:read")))
        .hasStatus(403)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("customer_required");
  }

  @Test
  void noSessionIsCreated() {
    assertThat(call("/test/me", TestTokens.customer("cus_42")))
        .hasStatusOk()
        .doesNotContainHeader("Set-Cookie");
  }

  private MvcTestResult call(String path, String token) {
    return mvc.get().uri(path).header("Authorization", "Bearer " + token).exchange();
  }

  private MvcTestResult postAs(String token) {
    return mvc.post()
        .uri("/internal/v1/postings")
        .header("Authorization", "Bearer " + token)
        .exchange();
  }
}
