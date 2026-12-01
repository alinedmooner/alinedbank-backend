package dev.alinedbank.platform.messaging;

import java.util.List;
import java.util.Map;
import org.apache.avro.util.ClassSecurityValidator;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaConsumerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Gives a service that declares {@link ConsumedTopic} beans idempotent event handling, the error
 * handler every listener container uses, and its dead-letter topics. The service adds {@code
 * classpath:db/platform/messaging} to its Flyway locations to get the {@code processed_event}
 * table.
 */
@AutoConfiguration(
    afterName = {
      "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
      "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
      "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration"
    },
    beforeName = "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration")
@ConditionalOnBean(ConsumedTopic.class)
@EnableConfigurationProperties(MessagingProperties.class)
@EnableScheduling
public class PlatformMessagingAutoConfiguration {

  /** Package of every generated event class, the only one Avro may instantiate. */
  private static final String EVENTS_PACKAGE = "dev.alinedbank.events";

  static {
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.DEFAULT, type -> EVENTS_PACKAGE.equals(type.getPackageName())));
  }

  /** Creates the auto-configuration. */
  public PlatformMessagingAutoConfiguration() {}

  /**
   * Consumes keys as text and values as raw bytes, decoded later by {@link EventDecoder}, so a
   * failed record can be dead-lettered exactly as it arrived. Reads only committed records and
   * starts from the beginning of a topic when a consumer group is new.
   *
   * @return the customization of Spring Boot's consumer factory
   */
  @Bean
  DefaultKafkaConsumerFactoryCustomizer rawEventConsumers() {
    return factory ->
        factory.updateConfigs(
            Map.of(
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,
                StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,
                ByteArrayDeserializer.class,
                ConsumerConfig.ISOLATION_LEVEL_CONFIG,
                "read_committed",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,
                "earliest"));
  }

  /**
   * The decoder of record values.
   *
   * @param properties Schema Registry's URL
   * @return the decoder
   */
  @Bean(destroyMethod = "close")
  EventDecoder eventDecoder(MessagingProperties properties) {
    return new EventDecoder(properties.schemaRegistryUrl());
  }

  /**
   * The idempotent handler listeners call.
   *
   * @param decoder decodes record values
   * @param jdbc writes markers
   * @param transactionManager the service's database transactions
   * @return the handler
   */
  @Bean
  IdempotentEvents idempotentEvents(
      EventDecoder decoder, JdbcClient jdbc, PlatformTransactionManager transactionManager) {
    return new IdempotentEvents(decoder, jdbc, new TransactionTemplate(transactionManager));
  }

  /**
   * The purge of old markers.
   *
   * @param jdbc deletes markers
   * @param properties the retention
   * @return the purger
   */
  @Bean
  ProcessedEventPurger processedEventPurger(JdbcClient jdbc, MessagingProperties properties) {
    return new ProcessedEventPurger(jdbc, properties);
  }

  /**
   * The error handler of every listener container, picked up by Spring Boot's container factory.
   * Poison records go to the dead-letter topic at once; transient failures are retried without
   * limit; anything else is retried with an exponential back-off and then dead-lettered.
   *
   * @param producers Spring Boot's producer factory, whose settings the dead-letter producer reuses
   * @param properties retry settings
   * @return the error handler
   */
  @Bean
  CommonErrorHandler eventErrorHandler(
      ProducerFactory<?, ?> producers, MessagingProperties properties) {
    // Spring Boot's producer settings (servers, security), with raw values and full durability.
    @SuppressWarnings("unchecked")
    ProducerFactory<String, byte[]> rawProducers =
        (ProducerFactory<String, byte[]>)
            producers.copyWithConfigurationOverride(
                Map.of(
                    ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,
                    StringSerializer.class,
                    ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                    ByteArraySerializer.class,
                    ProducerConfig.ACKS_CONFIG,
                    "all",
                    ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG,
                    true));
    KafkaTemplate<String, byte[]> deadLetters = new KafkaTemplate<>(rawProducers);
    // A negative partition lets Kafka choose: dead-letter topics need not mirror the source's.
    DeadLetterPublishingRecoverer recoverer =
        new DeadLetterPublishingRecoverer(
            deadLetters,
            (record, failure) ->
                new TopicPartition(record.topic() + ConsumedTopic.DEAD_LETTER_SUFFIX, -1));

    MessagingProperties.Retry retry = properties.retry();
    ExponentialBackOffWithMaxRetries unknownCause =
        new ExponentialBackOffWithMaxRetries(Math.max(0, retry.maxAttempts() - 1));
    unknownCause.setInitialInterval(retry.initialInterval().toMillis());
    unknownCause.setMaxInterval(retry.maxInterval().toMillis());
    unknownCause.setMultiplier(2.0);

    DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, unknownCause);
    handler.addNotRetryableExceptions(PoisonEventException.class);
    BackOff untilItWorks =
        new FixedBackOff(
            properties.transientRetryInterval().toMillis(), FixedBackOff.UNLIMITED_ATTEMPTS);
    handler.setBackOffFunction(
        (record, failure) -> backOffFor(FailureClassifier.classify(failure), untilItWorks));
    return handler;
  }

  /**
   * The service's dead-letter topics, created at start-up by Spring Kafka's admin.
   *
   * @param topics the consumed topics
   * @param properties replication of the dead-letter topics
   * @return the topics to create
   */
  @Bean
  KafkaAdmin.NewTopics deadLetterTopics(
      List<ConsumedTopic> topics, MessagingProperties properties) {
    return new KafkaAdmin.NewTopics(
        topics.stream()
            .map(topic ->
                TopicBuilder.name(topic.deadLetterTopic())
                    .partitions(1)
                    .replicas(properties.replicationFactor())
                    .build())
            .toArray(NewTopic[]::new));
  }

  /**
   * Chooses the back-off of a failure.
   *
   * @param kind what the failure means
   * @param untilItWorks the back-off of transient failures
   * @return the back-off, or {@code null} for the handler's default (unknown causes)
   */
  private static @Nullable BackOff backOffFor(FailureClassifier.Kind kind, BackOff untilItWorks) {
    return switch (kind) {
      case POISON -> new FixedBackOff(0, 0);
      case TRANSIENT -> untilItWorks;
      case OTHER -> null;
    };
  }
}
