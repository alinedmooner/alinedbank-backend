package dev.alinedbank.gateway;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Client;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;

import dev.alinedbank.platform.testsupport.ContainerImages;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.containers.GenericContainer;

/**
 * The BFF as the front-end's conventions describe it. Sign-in and registration start an
 * authorization code flow with PKCE at Keycloak; the session lives in Valkey behind a {@code
 * SESSION} cookie ({@code HttpOnly; Secure; SameSite=Strict}); {@code GET /api/v1/session} is 401
 * problem details without a session, never a redirect; unsafe requests need the {@code
 * X-XSRF-TOKEN} header; sign-out answers 204. Customer requests under {@code /api/v1} reach the
 * services with the customer's access token and without the browser's cookies.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GatewayIT {

  static final GenericContainer<?> VALKEY =
      new GenericContainer<>(ContainerImages.VALKEY).withExposedPorts(6379);
  static final StubServer ACCOUNTS = StubServer.start("{\"items\": [], \"totals\": []}");
  static final StubServer PAYMENTS = StubServer.start("{\"items\": []}");
  static final StubServer CUSTOMERS =
      StubServer.start(
          "{\"id\": \"c-1\", \"displayName\": \"Luis\", \"market\": \"MX\","
              + " \"status\": \"ACTIVE\", \"locale\": \"es-MX\"}");

  @DynamicPropertySource
  static void environment(DynamicPropertyRegistry registry) {
    VALKEY.start();
    registry.add("spring.data.redis.host", VALKEY::getHost);
    registry.add("spring.data.redis.port", () -> VALKEY.getMappedPort(6379));
    registry.add("ACCOUNT_SERVICE_URL", ACCOUNTS::url);
    registry.add("CUSTOMER_SERVICE_URL", CUSTOMERS::url);
    registry.add("PAYMENT_SERVICE_URL", PAYMENTS::url);
    registry.add("OAUTH_AUTHORIZATION_URI", () -> "http://keycloak.test/auth");
    registry.add("OAUTH_TOKEN_URI", () -> "http://keycloak.test/token");
    registry.add("OAUTH_JWK_SET_URI", () -> "http://keycloak.test/certs");
    registry.add("OAUTH_USER_INFO_URI", () -> "http://keycloak.test/userinfo");
    registry.add("OAUTH_END_SESSION_URI", () -> "http://keycloak.test/logout");
  }

  @Autowired MockMvcTester mvc;

  @BeforeEach
  void forgetRequests() {
    ACCOUNTS.clear();
    CUSTOMERS.clear();
    PAYMENTS.clear();
  }

  @Test
  void withoutASessionTheSessionIsA401ProblemNotARedirect() {
    assertThat(mvc.get().uri("/api/v1/session"))
        .hasStatus(401)
        .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unauthenticated");
    assertThat(mvc.get().uri("/api/v1/accounts")).hasStatus(401);
    assertThat(ACCOUNTS.received()).isEmpty();
  }

  @Test
  void signingInStartsAnAuthorizationCodeFlowWithPkceInAStrictSession() {
    MvcTestResult started = mvc.get().uri("/oauth2/authorization/keycloak").exchange();

    assertThat(started).hasStatus(302);
    String location = started.getResponse().getHeader("Location");
    assertThat(location)
        .startsWith("http://keycloak.test/auth?")
        .contains("response_type=code")
        .contains("code_challenge=")
        .contains("code_challenge_method=S256")
        .contains("scope=openid")
        .doesNotContain("prompt=");
    assertThat(String.join("\n", started.getResponse().getHeaders("Set-Cookie")))
        .contains("SESSION=")
        .contains("HttpOnly")
        .contains("Secure")
        .containsIgnoringCase("SameSite=Strict");
  }

  @Test
  void registeringAsksKeycloakForItsSignUpPage() {
    MvcTestResult started =
        mvc.get().uri("/oauth2/authorization/keycloak").param("prompt", "create").exchange();

    assertThat(started).hasStatus(302);
    assertThat(started.getResponse().getHeader("Location")).contains("prompt=create");
  }

  @Test
  void withoutCustomerServiceTheSessionDescribesTheCustomerFromTheToken() {
    CUSTOMERS.answerWith(503);
    String customer = UUID.randomUUID().toString();

    MvcTestResult session =
        mvc.get()
            .uri("/api/v1/session")
            .with(
                oidcLogin()
                    .idToken(token ->
                        token
                            .claim("customer_id", customer)
                            .claim("given_name", "Ana")
                            .claim("market", "ES")
                            .claim("customer_status", "ACTIVE")
                            .claim("locale", "es-ES")))
            .exchange();

    assertThat(session).hasStatusOk();
    assertThat(session).bodyJson().extractingPath("$.customer.id").isEqualTo(customer);
    assertThat(session).bodyJson().extractingPath("$.customer.displayName").isEqualTo("Ana");
    assertThat(session).bodyJson().extractingPath("$.customer.market").isEqualTo("ES");
    assertThat(session).bodyJson().extractingPath("$.customer.status").isEqualTo("ACTIVE");
    assertThat(session).bodyJson().extractingPath("$.customer.locale").isEqualTo("es-ES");
    assertThat(session).bodyJson().extractingPath("$.idleTimeoutSeconds").isEqualTo(300);
    assertThat(String.join("\n", session.getResponse().getHeaders("Set-Cookie")))
        .contains("XSRF-TOKEN=");
  }

  @Test
  void withoutCustomerServiceANewCustomerWithoutAttributesIsPendingKyc() {
    CUSTOMERS.answerWith(503);
    MvcTestResult session =
        mvc.get()
            .uri("/api/v1/session")
            .with(
                oidcLogin()
                    .idToken(token -> token.subject("kc-user-1").claim("given_name", "Luis")))
            .exchange();

    assertThat(session).hasStatusOk();
    assertThat(session).bodyJson().extractingPath("$.customer.id").isEqualTo("kc-user-1");
    assertThat(session).bodyJson().extractingPath("$.customer.status").isEqualTo("PENDING_KYC");
  }

  @Test
  void accountsReachAccountServiceWithTheCustomersTokenAndWithoutCookies() {
    MvcTestResult proxied =
        mvc.get()
            .uri("/api/v1/accounts")
            .cookie(new Cookie("SESSION", "browser-session"), new Cookie("XSRF-TOKEN", "x"))
            .with(oidcLogin())
            .with(
                oauth2Client("keycloak")
                    .accessToken(
                        new OAuth2AccessToken(
                            OAuth2AccessToken.TokenType.BEARER,
                            "customer-token-123",
                            Instant.now(),
                            Instant.now().plusSeconds(300))))
            .exchange();

    assertThat(proxied).hasStatusOk();
    assertThat(proxied).bodyJson().extractingPath("$.items").asArray().isEmpty();
    List<StubServer.Received> received = ACCOUNTS.received();
    assertThat(received).hasSize(1);
    assertThat(received.getFirst().path()).isEqualTo("/api/v1/accounts");
    assertThat(received.getFirst().header("Authorization")).isEqualTo("Bearer customer-token-123");
    assertThat(received.getFirst().hasHeader("Cookie")).isFalse();
  }

  @Test
  void theSessionTakesWhoTheCustomerIsFromCustomerService() {
    MvcTestResult session =
        mvc.get()
            .uri("/api/v1/session")
            .with(oidcLogin().idToken(token -> token.claim("given_name", "Ana")))
            .with(oauth2Client("keycloak").accessToken(token("customer-token-456")))
            .exchange();

    assertThat(session).hasStatusOk();
    assertThat(session).bodyJson().extractingPath("$.customer.status").isEqualTo("ACTIVE");
    assertThat(session).bodyJson().extractingPath("$.customer.market").isEqualTo("MX");
    assertThat(session).bodyJson().extractingPath("$.customer.displayName").isEqualTo("Luis");
    assertThat(CUSTOMERS.received().getFirst().path()).isEqualTo("/api/v1/customers/me");
    assertThat(CUSTOMERS.received().getFirst().header("Authorization"))
        .isEqualTo("Bearer customer-token-456");
  }

  @Test
  void onboardingReachesCustomerServiceWithTheCustomersToken() {
    MvcTestResult proxied =
        mvc.get()
            .uri("/api/v1/onboarding")
            .with(oidcLogin())
            .with(oauth2Client("keycloak").accessToken(token("customer-token-789")))
            .exchange();

    assertThat(proxied).hasStatusOk();
    assertThat(CUSTOMERS.received().getFirst().path()).isEqualTo("/api/v1/onboarding");
    assertThat(CUSTOMERS.received().getFirst().header("Authorization"))
        .isEqualTo("Bearer customer-token-789");
    assertThat(CUSTOMERS.received().getFirst().hasHeader("Cookie")).isFalse();
  }

  @Test
  void paymentsAndBeneficiariesReachPaymentServiceWithTheKeyAndTheCustomersToken() {
    MvcTestResult page = mvc.get().uri("/api/v1/session").with(oidcLogin()).exchange();
    Cookie xsrf = requireNonNull(page.getResponse().getCookie("XSRF-TOKEN"));
    PAYMENTS.clear();

    assertThat(
            mvc.get()
                .uri("/api/v1/beneficiaries")
                .with(oidcLogin())
                .with(oauth2Client("keycloak").accessToken(token("customer-token-321"))))
        .hasStatusOk();
    assertThat(
            mvc.post()
                .uri("/api/v1/payments")
                .with(oidcLogin())
                .with(oauth2Client("keycloak").accessToken(token("customer-token-321")))
                .cookie(xsrf)
                .header("X-XSRF-TOKEN", xsrf.getValue())
                .header("Idempotency-Key", "key-1")
                .contentType("application/json")
                .content("{}"))
        .hasStatusOk();

    assertThat(PAYMENTS.received())
        .extracting(StubServer.Received::path)
        .containsExactly("/api/v1/beneficiaries", "/api/v1/payments");
    assertThat(PAYMENTS.received().get(1).header("Authorization"))
        .isEqualTo("Bearer customer-token-321");
    assertThat(PAYMENTS.received().get(1).header("Idempotency-Key")).isEqualTo("key-1");
    assertThat(PAYMENTS.received().get(1).hasHeader("X-XSRF-TOKEN")).isFalse();
  }

  private static OAuth2AccessToken token(String value) {
    return new OAuth2AccessToken(
        OAuth2AccessToken.TokenType.BEARER, value, Instant.now(), Instant.now().plusSeconds(300));
  }

  @Test
  void unsafeRequestsNeedTheCsrfHeaderAndSigningOutIs204() {
    assertThat(mvc.post().uri("/logout").with(oidcLogin())).hasStatus(403);

    // As the front-end does: read the XSRF-TOKEN cookie, send it back in X-XSRF-TOKEN.
    MvcTestResult page = mvc.get().uri("/api/v1/session").with(oidcLogin()).exchange();
    Cookie xsrf = requireNonNull(page.getResponse().getCookie("XSRF-TOKEN"));

    assertThat(
            mvc.post()
                .uri("/logout")
                .with(oidcLogin())
                .cookie(xsrf)
                .header("X-XSRF-TOKEN", xsrf.getValue()))
        .hasStatus(204);
  }
}
