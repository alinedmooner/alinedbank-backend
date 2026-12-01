package dev.alinedbank.platform.outbox;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Settings of the outbox, under {@code alinedbank.outbox}.
 *
 * @param schemaRegistryUrl Schema Registry, where event schemas are registered from {@code
 *     schemas/}; {@code mock://<scope>} in tests
 * @param retention how long events stay in the table after they were written; Debezium reads them
 *     within seconds, the rest is a safety margin
 * @param replicationFactor replication of the topics the service owns: 1 locally, 3 in production
 * @param minInsyncReplicas replicas that must acknowledge a write: 1 locally, 2 in production
 */
@ConfigurationProperties("alinedbank.outbox")
public record OutboxProperties(
    String schemaRegistryUrl, Duration retention, short replicationFactor, int minInsyncReplicas) {

  /**
   * Applies the defaults.
   *
   * @param schemaRegistryUrl Schema Registry's URL; required
   * @param retention retention of events in the table, seven days when absent
   * @param replicationFactor topic replication, 1 when absent
   * @param minInsyncReplicas minimum in-sync replicas, 1 when absent
   */
  @ConstructorBinding
  public OutboxProperties(
      String schemaRegistryUrl,
      @Nullable Duration retention,
      @Nullable Short replicationFactor,
      @Nullable Integer minInsyncReplicas) {
    this(
        schemaRegistryUrl,
        retention == null ? Duration.ofDays(7) : retention,
        replicationFactor == null ? 1 : replicationFactor.shortValue(),
        minInsyncReplicas == null ? 1 : minInsyncReplicas.intValue());
  }
}
