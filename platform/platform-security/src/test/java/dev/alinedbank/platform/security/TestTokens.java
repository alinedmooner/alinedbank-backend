package dev.alinedbank.platform.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Signs real RS256 tokens with a key generated for the test run, so the resource server's actual
 * signature, issuer, audience and expiry checks are exercised. No private key is ever committed.
 */
final class TestTokens {

  static final String ISSUER = "https://auth.alinedbank.test/realms/alinedbank";
  static final String AUDIENCE = "ledger-service";

  private static final RSAKey KEY = generate();

  private TestTokens() {}

  /** Writes the public key as PEM and returns its location for {@code public-key-location}. */
  static String publicKeyLocation() {
    try {
      Path file = Files.createTempFile("alinedbank-test-key", ".pem");
      String pem =
          "-----BEGIN PUBLIC KEY-----\n"
              + Base64.getMimeEncoder().encodeToString(KEY.toRSAPublicKey().getEncoded())
              + "\n-----END PUBLIC KEY-----\n";
      Files.writeString(file, pem);
      file.toFile().deleteOnExit();
      return file.toUri().toString();
    } catch (IOException | JOSEException failure) {
      throw new IllegalStateException(failure);
    }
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
