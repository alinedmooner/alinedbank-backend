package dev.alinedbank.platform.idempotency;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Settings of {@code Idempotency-Key} handling, under {@code alinedbank.idempotency}.
 *
 * @param lease how long a claim blocks repeats while the first request runs; after it, a repeat may
 *     take the claim over (the first request is presumed dead)
 * @param retention how long keys and responses are kept; the contract promises at least 24 hours
 * @param maxBodySize largest request body, in bytes, accepted on idempotent endpoints
 */
@ConfigurationProperties("alinedbank.idempotency")
public record IdempotencyProperties(Duration lease, Duration retention, int maxBodySize) {

  /**
   * Applies the defaults.
   *
   * @param lease thirty seconds when absent
   * @param retention two days when absent
   * @param maxBodySize one mebibyte when absent
   */
  @ConstructorBinding
  public IdempotencyProperties(
      @Nullable Duration lease, @Nullable Duration retention, @Nullable Integer maxBodySize) {
    this(
        lease == null ? Duration.ofSeconds(30) : lease,
        retention == null ? Duration.ofDays(2) : retention,
        maxBodySize == null ? 1024 * 1024 : maxBodySize.intValue());
  }
}
