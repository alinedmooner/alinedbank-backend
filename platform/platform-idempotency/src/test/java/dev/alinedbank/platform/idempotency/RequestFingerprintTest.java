package dev.alinedbank.platform.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** A request's fingerprint changes with its method, its target or any byte of its body. */
class RequestFingerprintTest {

  private static final byte[] BODY = "{\"to\": \"luis\"}".getBytes(StandardCharsets.UTF_8);

  @Test
  void isStableForTheSameRequest() {
    assertThat(RequestFingerprint.of("POST", "/v1/transfers", BODY))
        .isEqualTo(RequestFingerprint.of("POST", "/v1/transfers", BODY.clone()))
        .hasSize(32);
  }

  @Test
  void changesWithMethodTargetOrBody() {
    byte[] fingerprint = RequestFingerprint.of("POST", "/v1/transfers", BODY);

    assertThat(RequestFingerprint.of("PUT", "/v1/transfers", BODY)).isNotEqualTo(fingerprint);
    assertThat(RequestFingerprint.of("POST", "/v1/payments", BODY)).isNotEqualTo(fingerprint);
    assertThat(
            RequestFingerprint.of(
                "POST", "/v1/transfers", "{\"to\": \"luis\" }".getBytes(StandardCharsets.UTF_8)))
        .isNotEqualTo(fingerprint);
  }

  @Test
  void cannotBeForgedByMovingBytesBetweenParts() {
    assertThat(RequestFingerprint.of("POST", "/a", "b".getBytes(StandardCharsets.UTF_8)))
        .isNotEqualTo(RequestFingerprint.of("POST", "/ab", new byte[0]));
  }
}
