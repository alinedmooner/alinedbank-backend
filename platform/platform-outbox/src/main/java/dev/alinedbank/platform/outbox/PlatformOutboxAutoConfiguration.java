package dev.alinedbank.platform.outbox;

import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Gives a service that declares {@link EventTopic} beans an {@link Outbox}, creates its topics and
 * purges old events. The service adds {@code classpath:db/platform/outbox} to its Flyway locations
 * to get the table.
 */
@AutoConfiguration(
    afterName = {
      "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
      "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration"
    })
@ConditionalOnBean(EventTopic.class)
@EnableConfigurationProperties(OutboxProperties.class)
@EnableScheduling
public class PlatformOutboxAutoConfiguration {

  static {
    TrustedEventClasses.install();
  }

  /** Creates the auto-configuration. */
  public PlatformOutboxAutoConfiguration() {}

  /**
   * No trace when the observability platform is absent.
   *
   * @return a trace context that never has a trace
   */
  @Bean
  @ConditionalOnMissingBean
  TraceContext noTraceContext() {
    return () -> null;
  }

  /**
   * The publisher, after checking every declared topic's schema and resolving its id.
   *
   * @param jdbc writes to the outbox table
   * @param topics the declared topics
   * @param properties Schema Registry's URL
   * @param traces the trace of the current request
   * @return the publisher
   */
  @Bean
  Outbox outbox(
      JdbcClient jdbc, List<EventTopic> topics, OutboxProperties properties, TraceContext traces) {
    return new Outbox(
        jdbc, SchemaIds.resolve(topics, properties.schemaRegistryUrl()), topics, traces);
  }

  /**
   * The purge of old events.
   *
   * @param jdbc deletes from the outbox table
   * @param properties the retention
   * @return the purger
   */
  @Bean
  OutboxPurger outboxPurger(JdbcClient jdbc, OutboxProperties properties) {
    return new OutboxPurger(jdbc, properties);
  }

  /**
   * The service's topics, with the configured replication.
   *
   * @param topics the declared topics
   * @param properties replication settings
   * @return the topics to create
   */
  @Bean
  OutboxTopics outboxTopics(List<EventTopic> topics, OutboxProperties properties) {
    return new OutboxTopics(
        topics.stream()
            .map(topic ->
                TopicBuilder.name(topic.name())
                    .partitions(topic.partitions())
                    .replicas(properties.replicationFactor())
                    .configs(
                        Map.of(
                            TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG,
                            Integer.toString(properties.minInsyncReplicas())))
                    .build())
            .toList());
  }

  /**
   * Hands the topics to Spring Kafka's admin, which creates the missing ones at start-up. Topics
   * are never created automatically by the broker.
   *
   * @param topics the service's topics
   * @return the topics for {@code KafkaAdmin}
   */
  @Bean
  KafkaAdmin.NewTopics outboxNewTopics(OutboxTopics topics) {
    return new KafkaAdmin.NewTopics(topics.newTopics().toArray(NewTopic[]::new));
  }
}
