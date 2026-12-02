package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.money.Money;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.random.RandomGenerator;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * One-time codes for strong customer authentication with dynamic linking (PSD2 RTS, article 5): a
 * code is bound to one payment, its amount and its payee. Only an HMAC of all of them is kept, so
 * the code is never stored and a code for one amount or payee confirms no other.
 */
public final class OneTimeCodes {

  /** The MAC algorithm. */
  private static final String ALGORITHM = "HmacSHA256";

  /** The service's secret key for the binding. */
  private final SecretKeySpec key;

  /**
   * Creates the codes with a secret key.
   *
   * @param key the secret, at least 32 bytes
   */
  public OneTimeCodes(byte[] key) {
    if (key.length < 32) {
      throw new IllegalArgumentException("The one-time code key needs at least 32 bytes");
    }
    this.key = new SecretKeySpec(key.clone(), ALGORITHM);
  }

  /**
   * Draws a new code.
   *
   * @param random the source of randomness; a secure one outside tests
   * @return six digits
   */
  public String newCode(RandomGenerator random) {
    return "%06d".formatted(random.nextInt(1_000_000));
  }

  /**
   * Binds a code to a payment, its amount and its payee.
   *
   * @param payment the payment
   * @param amount its amount
   * @param payeeName its payee, as shown to the customer
   * @param code the code
   * @return the binding, 64 hex digits
   */
  public String bind(UUID payment, Money amount, String payeeName, String code) {
    try {
      Mac mac = Mac.getInstance(ALGORITHM);
      mac.init(key);
      String message =
          String.join(
              "\n",
              payment.toString(),
              Long.toString(amount.amountMinor()),
              amount.currency().getCurrencyCode(),
              payeeName,
              code);
      return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException | InvalidKeyException unavailable) {
      throw new IllegalStateException("HMAC-SHA-256 is not available", unavailable);
    }
  }

  /**
   * Checks a code against a binding, in constant time.
   *
   * @param binding the binding kept for the payment
   * @param payment the payment
   * @param amount its amount
   * @param payeeName its payee
   * @param code the code the customer entered
   * @return whether the code confirms exactly that payment, amount and payee
   */
  public boolean matches(
      String binding, UUID payment, Money amount, String payeeName, String code) {
    return MessageDigest.isEqual(
        binding.getBytes(StandardCharsets.US_ASCII),
        bind(payment, amount, payeeName, code).getBytes(StandardCharsets.US_ASCII));
  }
}
