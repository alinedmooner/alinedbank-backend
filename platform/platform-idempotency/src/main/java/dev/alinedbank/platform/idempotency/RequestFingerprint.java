package dev.alinedbank.platform.idempotency;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The SHA-256 fingerprint of a request: its method, its target and its body, each prefixed with its
 * length so bytes cannot move from one part to another without changing the result. Two requests
 * with the same key are the same intent only if their fingerprints match.
 */
final class RequestFingerprint {

  /** Not instantiable. */
  private RequestFingerprint() {}

  /**
   * Computes a fingerprint.
   *
   * @param method the HTTP method
   * @param target the path and query
   * @param body the body bytes
   * @return 32 bytes
   */
  static byte[] of(String method, String target, byte[] body) {
    MessageDigest digest = sha256();
    update(digest, method.getBytes(StandardCharsets.UTF_8));
    update(digest, target.getBytes(StandardCharsets.UTF_8));
    update(digest, body);
    return digest.digest();
  }

  /**
   * Adds one length-prefixed part.
   *
   * @param digest the digest
   * @param part the part
   */
  private static void update(MessageDigest digest, byte[] part) {
    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(part.length).array());
    digest.update(part);
  }

  /**
   * Returns a SHA-256 digest.
   *
   * @return the digest
   */
  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException impossible) {
      // Every Java platform must provide SHA-256.
      throw new IllegalStateException(impossible);
    }
  }
}
