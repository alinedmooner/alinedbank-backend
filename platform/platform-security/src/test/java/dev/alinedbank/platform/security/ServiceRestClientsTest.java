package dev.alinedbank.platform.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

/**
 * Service-to-service calls carry a client-credentials token from the authorization server, fetched
 * once and reused while it is valid.
 */
class ServiceRestClientsTest {

  private static HttpServer server;
  private static final AtomicInteger TOKEN_REQUESTS = new AtomicInteger();
  private static final List<String> AUTHORIZATIONS = new CopyOnWriteArrayList<>();

  private final ApplicationContextRunner context =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  OAuth2ClientAutoConfiguration.class, PlatformSecurityAutoConfiguration.class))
          .withPropertyValues(
              "spring.security.oauth2.client.registration.ledger.client-id=payment-service",
              "spring.security.oauth2.client.registration.ledger.client-secret=secret",
              "spring.security.oauth2.client.registration.ledger.authorization-grant-type="
                  + "client_credentials",
              "spring.security.oauth2.client.registration.ledger.scope=ledger:post",
              "spring.security.oauth2.client.provider.ledger.token-uri=" + baseUrl() + "/token");

  @BeforeAll
  static void startAuthorizationServerAndLedger() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/token",
        exchange -> {
          TOKEN_REQUESTS.incrementAndGet();
          byte[] body =
              "{\"access_token\":\"service-token\",\"token_type\":\"Bearer\",\"expires_in\":300}"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.createContext(
        "/internal/v1/balances",
        exchange -> {
          AUTHORIZATIONS.add(exchange.getRequestHeaders().getFirst("Authorization"));
          byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          exchange.getResponseBody().write(body);
          exchange.close();
        });
    server.start();
  }

  @AfterAll
  static void stop() {
    server.stop(0);
  }

  @Test
  void callsCarryOneCachedServiceToken() {
    context.run(app -> {
      RestClient ledger =
          app.getBean(ServiceRestClients.class).forRegistration("ledger", baseUrl());

      ledger.get().uri("/internal/v1/balances").retrieve().toBodilessEntity();
      ledger.get().uri("/internal/v1/balances").retrieve().toBodilessEntity();

      assertThat(AUTHORIZATIONS).containsExactly("Bearer service-token", "Bearer service-token");
      assertThat(TOKEN_REQUESTS).hasValue(1);
    });
  }

  @Test
  void isOnlyAvailableWhenClientsAreRegistered() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(PlatformSecurityAutoConfiguration.class))
        .run(app -> assertThat(app).doesNotHaveBean(ServiceRestClients.class));
  }

  private static String baseUrl() {
    return server == null
        ? "http://127.0.0.1:1"
        : "http://127.0.0.1:" + server.getAddress().getPort();
  }
}
