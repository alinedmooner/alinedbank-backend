package dev.alinedbank.platform.messaging;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Settings of event consumption, under {@code alinedbank.messaging}.
 *
 * @param schemaRegistryUrl Schema Registry, where writers' schemas are fetched; {@code mock://} in
 *     tests
 * @param retry how failures that are neither poison nor transient are retried
 * @param transientRetryInterval wait between attempts while the infrastructure is unavailable
 * @param processedRetention how long markers of applied events are kept
 * @param replicationFactor replication of the dead-letter topics: 1 locally, 3 in production
 */
@ConfigurationProperties("alinedbank.messaging")
public record MessagingProperties(
    String schemaRegistryUrl,
    Retry retry,
    Duration transientRetryInterval,
    Duration processedRetention,
    short replicationFactor) {

  /**
   * Applies the defaults.
   *
   * @param schemaRegistryUrl Schema Registry's URL; required
   * @param retry retry settings, defaults when absent
   * @param transientRetryInterval one second when absent
   * @param processedRetention ninety days when absent
   * @param replicationFactor 1 when absent
   */
  @ConstructorBinding
  public MessagingProperties(
      String schemaRegistryUrl,
      @Nullable Retry retry,
      @Nullable Duration transientRetryInterval,
      @Nullable Duration processedRetention,
      @Nullable Short replicationFactor) {
    this(
        schemaRegistryUrl,
        retry == null ? new Retry(null, null, null) : retry,
        transientRetryInterval == null ? Duration.ofSeconds(1) : transientRetryInterval,
        processedRetention == null ? Duration.ofDays(90) : processedRetention,
        replicationFactor == null ? 1 : replicationFactor.shortValue());
  }

  /**
   * Retries of failures of unknown cause, with an exponential back-off.
   *
   * @param maxAttempts attempts in total, the first one included, before the record is
   *     dead-lettered
   * @param initialInterval wait before the second attempt; doubled after each one
   * @param maxInterval longest wait between attempts
   */
  public record Retry(int maxAttempts, Duration initialInterval, Duration maxInterval) {

    /**
     * Applies the defaults: three attempts, starting at 200 milliseconds, at most five seconds.
     *
     * @param maxAttempts attempts in total, 3 when absent
     * @param initialInterval first wait, 200 ms when absent
     * @param maxInterval longest wait, 5 s when absent
     */
    @ConstructorBinding
    public Retry(
        @Nullable Integer maxAttempts,
        @Nullable Duration initialInterval,
        @Nullable Duration maxInterval) {
      this(
          maxAttempts == null ? 3 : maxAttempts.intValue(),
          initialInterval == null ? Duration.ofMillis(200) : initialInterval,
          maxInterval == null ? Duration.ofSeconds(5) : maxInterval);
    }
  }
}
