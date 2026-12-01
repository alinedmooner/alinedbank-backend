package dev.alinedbank.platform.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Signs real RS256 tokens with a key generated for the test run, so the resource server's actual
 * signature, issuer, audience and expiry checks are exercised. No private key is ever committed.
 */
final class TestTokens {

  static final String ISSUER = "https://auth.alinedbank.test/realms/alinedbank";
  static final String AUDIENCE = "ledger-service";

  private static final RSAKey KEY = generate();

  private static @Nullable HttpServer jwks;

  private TestTokens() {}

  /**
   * Serves the public key as a JSON Web Key Set, as Keycloak does at {@code
   * /protocol/openid-connect/certs}, and returns its URL for {@code jwk-set-uri}.
   */
  static synchronized String jwkSetUri() {
    HttpServer server = jwks;
    if (server == null) {
      try {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      } catch (IOException failure) {
        throw new UncheckedIOException(failure);
      }
      byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
      server.createContext(
          "/certs",
          exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
          });
      server.start();
      jwks = server;
    }
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/certs";
  }

  /** A customer's token with the given scopes, valid for five minutes. */
  static String customer(String customerId, String... scopes) {
    return sign(claims ->
        claims
            .subject("user-" + customerId)
            .claim("customer_id", customerId)
            .claim("scope", String.join(" ", scopes))
            .claim("realm_access", Map.of("roles", List.of("customer"))));
  }

  /** A service account's token with the given scopes. */
  static String service(String clientId, String... scopes) {
    return sign(claims ->
        claims
            .subject("service-account-" + clientId)
            .claim("azp", clientId)
            .claim("scope", String.join(" ", scopes)));
  }

  /** A token built from the defaults and then changed by {@code changes}. */
  static String sign(Consumer<JWTClaimsSet.Builder> changes) {
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(AUDIENCE)
            .subject("someone")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)));
    changes.accept(claims);
    try {
      SignedJWT jwt =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
              claims.build());
      jwt.sign(new RSASSASigner(KEY));
      return jwt.serialize();
    } catch (JOSEException failure) {
      throw new IllegalStateException(failure);
    }
  }

  private static RSAKey generate() {
    try {
      return new RSAKeyGenerator(2048).keyID("test").generate();
    } catch (JOSEException failure) {
      throw new UncheckedIOException(new IOException(failure));
    }
  }
}
