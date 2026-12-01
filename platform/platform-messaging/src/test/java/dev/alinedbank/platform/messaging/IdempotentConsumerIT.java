package dev.alinedbank.platform.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import dev.alinedbank.events.AccountOpenedTest;
import dev.alinedbank.platform.testsupport.ContainerImages;
import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.testutil.MockSchemaRegistry;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Consumers apply each event once, however often Kafka delivers it, and a bad event never blocks
 * its partition: it moves to the dead-letter topic with its original bytes.
 */
@SpringBootTest(
    properties = {
      "alinedbank.messaging.schema-registry-url=mock://messaging-it",
      "alinedbank.messaging.retry.max-attempts=3",
      "alinedbank.messaging.retry.initial-interval=PT0.05S",
      "spring.flyway.locations=classpath:db/platform/messaging,classpath:db/test",
      "spring.flyway.default-schema=account",
      "spring.flyway.schemas=account",
      "spring.flyway.create-schemas=false"
    })
class IdempotentConsumerIT {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("account");
  private static final KafkaContainer KAFKA = new KafkaContainer(ContainerImages.KAFKA);
  private static final String REGISTRY = "mock://messaging-it";
  private static final String DLT = MessagingTestApplication.TOPIC + ".dlt";

  @Autowired JdbcClient jdbc;
  @Autowired ProcessedEventPurger purger;

  @DynamicPropertySource
  static void stack(DynamicPropertyRegistry registry) {
    POSTGRES.start();
    KAFKA.start();
    registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    POSTGRES
        .database("account")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  @BeforeAll
  static void registerSchema() throws Exception {
    MockSchemaRegistry.getClientForScope("messaging-it")
        .register(
            MessagingTestApplication.TOPIC + "-value",
            new AvroSchema(AccountOpenedTest.getClassSchema()));
  }

  @Test
  void anEventDeliveredTwiceIsAppliedOnce() throws Exception {
    byte[] event = serialize(event("acc_twice"));

    send("acc_twice", event);
    send("acc_twice", event);
    send("acc_after", serialize(event("acc_after")));

    await().atMost(Duration.ofSeconds(30)).until(() -> applied("acc_after") == 1);
    assertThat(applied("acc_twice")).isOne();
  }

  @Test
  void anEventThatCannotBeReadMovesToTheDeadLetterTopicUnchanged() throws Exception {
    byte[] garbage = {1, 2, 3, 4, 5, 6};

    send("acc_poison", garbage);
    send("acc_behind_poison", serialize(event("acc_behind_poison")));

    await().atMost(Duration.ofSeconds(30)).until(() -> applied("acc_behind_poison") == 1);
    ConsumerRecord<String, byte[]> dead = deadLetter("acc_poison");
    assertThat(dead.value()).isEqualTo(garbage);
    assertThat(dead.headers().lastHeader("kafka_dlt-exception-fqcn")).isNotNull();
  }

  @Test
  void aListenerThatKeepsFailingMovesTheEventToTheDeadLetterTopicAfterItsRetries()
      throws Exception {
    byte[] event = serialize(event("always-fails-1"));

    send("always-fails-1", event);
    send("acc_behind_bug", serialize(event("acc_behind_bug")));

    await().atMost(Duration.ofSeconds(30)).until(() -> applied("acc_behind_bug") == 1);
    assertThat(deadLetter("always-fails-1").value()).isEqualTo(event);
    assertThat(applied("always-fails-1")).isZero();
  }

  @Test
  void aDatabaseOutageIsWaitedOutNotDeadLettered() throws Exception {
    MessagingTestApplication.OpenedAccounts.TRANSIENT_FAILURES_LEFT.set(5);

    send("flaky-db-1", serialize(event("flaky-db-1")));

    await().atMost(Duration.ofSeconds(60)).until(() -> applied("flaky-db-1") == 1);
    assertThat(deadLetters()).noneMatch(record -> "flaky-db-1".equals(record.key()));
  }

  @Test
  void processedMarkersArePurgedAfterTheirRetentionAndNeverRewritten() throws Exception {
    send("acc_old", serialize(event("acc_old")));
    await().atMost(Duration.ofSeconds(30)).until(() -> applied("acc_old") == 1);
    ServiceDatabase account = POSTGRES.database("account");
    try (var owner =
            DriverManager.getConnection(
                account.jdbcUrl(), account.ownerUser(), account.ownerPassword());
        var sql = owner.createStatement()) {
      sql.execute("UPDATE processed_event SET processed_at = now() - interval '400 days'");
    }
    try (var app =
            DriverManager.getConnection(
                account.jdbcUrl(), account.appUser(), account.appPassword());
        var sql = app.createStatement()) {
      assertThatThrownBy(() -> sql.execute("UPDATE processed_event SET consumer = 'x'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
    }

    assertThat(purger.purge()).isPositive();
    assertThat(jdbc.sql("SELECT count(*) FROM processed_event").query(Long.class).single())
        .isZero();
  }

  private long applied(String accountId) {
    return jdbc.sql("SELECT count(*) FROM opened_account WHERE account_id = ?")
        .param(accountId)
        .query(Long.class)
        .single();
  }

  private static AccountOpenedTest event(String accountId) {
    return AccountOpenedTest.newBuilder()
        .setEventId(UUID.randomUUID().toString())
        .setOccurredAt(Instant.parse("2026-12-01T09:00:00Z"))
        .setSchemaVersion(1)
        .setAccountId(accountId)
        .setCurrency("EUR")
        .build();
  }

  private static byte[] serialize(AccountOpenedTest event) {
    try (KafkaAvroSerializer serializer = new KafkaAvroSerializer()) {
      serializer.configure(
          Map.of(
              "schema.registry.url",
              REGISTRY,
              "auto.register.schemas",
              false,
              "use.latest.version",
              true),
          false);
      return serializer.serialize(MessagingTestApplication.TOPIC, event);
    }
  }

  private static void send(String key, byte[] value) throws Exception {
    try (KafkaProducer<String, byte[]> producer =
        new KafkaProducer<>(
            Map.of("bootstrap.servers", KAFKA.getBootstrapServers()),
            new StringSerializer(),
            new ByteArraySerializer())) {
      producer.send(new ProducerRecord<>(MessagingTestApplication.TOPIC, key, value)).get();
    }
  }

  private static ConsumerRecord<String, byte[]> deadLetter(String key) {
    List<ConsumerRecord<String, byte[]>> found = new ArrayList<>();
    await()
        .atMost(Duration.ofSeconds(30))
        .until(() -> {
          deadLetters().stream().filter(record -> key.equals(record.key())).forEach(found::add);
          return !found.isEmpty();
        });
    return found.getFirst();
  }

  private static List<ConsumerRecord<String, byte[]>> deadLetters() {
    try (KafkaConsumer<String, byte[]> consumer =
        new KafkaConsumer<>(
            Map.of("bootstrap.servers", KAFKA.getBootstrapServers()),
            new StringDeserializer(),
            new ByteArrayDeserializer())) {
      List<TopicPartition> partitions =
          consumer.partitionsFor(DLT).stream()
              .map(info -> new TopicPartition(info.topic(), info.partition()))
              .toList();
      consumer.assign(partitions);
      consumer.seekToBeginning(partitions);
      List<ConsumerRecord<String, byte[]>> records = new ArrayList<>();
      consumer.poll(Duration.ofSeconds(2)).forEach(records::add);
      return records;
    }
  }
}
