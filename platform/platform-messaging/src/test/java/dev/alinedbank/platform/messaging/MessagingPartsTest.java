package dev.alinedbank.platform.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import dev.alinedbank.events.AccountClosedTest;
import dev.alinedbank.events.AccountOpenedTest;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.testutil.MockSchemaRegistry;
import io.confluent.kafka.serializers.KafkaAvroSerializer;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.apache.avro.util.ClassSecurityValidator;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Topic declarations, decoding failures, consumer names and configuration defaults. */
class MessagingPartsTest {

  private static final String REGISTRY = "mock://messaging-parts";
  private static final String TOPIC = "account.opened-test.v1";

  @BeforeAll
  static void registerSchema() throws Exception {
    ClassSecurityValidator.setGlobal(
        ClassSecurityValidator.composite(
            ClassSecurityValidator.DEFAULT,
            type -> "dev.alinedbank.events".equals(type.getPackageName())));
    MockSchemaRegistry.getClientForScope("messaging-parts")
        .register(TOPIC + "-value", new AvroSchema(AccountOpenedTest.getClassSchema()));
  }

  @Test
  void consumedTopicsFollowTheConventionAndOwnADeadLetterTopic() {
    assertThat(ConsumedTopic.of(TOPIC).deadLetterTopic()).isEqualTo(TOPIC + ".dlt");
    assertThatThrownBy(() -> ConsumedTopic.of("Account.Opened"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void recordsThatAreNotTheExpectedEventArePoison() {
    try (EventDecoder decoder = new EventDecoder(REGISTRY)) {
      byte[] opened = serialize();

      assertThat(decoder.decode(TOPIC, opened, AccountOpenedTest.class).getAccountId())
          .isEqualTo("acc_1");
      assertThatThrownBy(() -> decoder.decode(TOPIC, null, AccountOpenedTest.class))
          .isInstanceOf(PoisonEventException.class);
      assertThatThrownBy(() -> decoder.decode(TOPIC, new byte[] {9, 9, 9}, AccountOpenedTest.class))
          .isInstanceOf(PoisonEventException.class);
      assertThatThrownBy(() -> decoder.decode(TOPIC, opened, AccountClosedTest.class))
          .isInstanceOf(PoisonEventException.class)
          .hasMessageContaining("AccountClosedTest");
    }
  }

  @Test
  void consumerNamesAreCheckedBeforeAnythingIsTouched() {
    JdbcClient jdbc = mock(JdbcClient.class);
    TransactionTemplate transactions = mock(TransactionTemplate.class);
    try (EventDecoder decoder = new EventDecoder(REGISTRY)) {
      IdempotentEvents events = new IdempotentEvents(decoder, jdbc, transactions);
      ConsumerRecord<String, byte[]> record =
          new ConsumerRecord<>(TOPIC, 0, 0, "acc_1", serialize());

      assertThatThrownBy(
              () -> events.handle("Opened Accounts", record, AccountOpenedTest.class, event -> {}))
          .isInstanceOf(IllegalArgumentException.class);
      verifyNoInteractions(jdbc, transactions);
    }
  }

  @Test
  void configurationHasSafeDefaults() {
    MessagingProperties properties = new MessagingProperties("mock://x", null, null, null, null);

    assertThat(properties.retry().maxAttempts()).isEqualTo(3);
    assertThat(properties.retry().initialInterval()).isEqualTo(Duration.ofMillis(200));
    assertThat(properties.retry().maxInterval()).isEqualTo(Duration.ofSeconds(5));
    assertThat(properties.transientRetryInterval()).isEqualTo(Duration.ofSeconds(1));
    assertThat(properties.processedRetention()).isEqualTo(Duration.ofDays(90));
    assertThat(properties.replicationFactor()).isEqualTo((short) 1);
  }

  private static byte[] serialize() {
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
      return serializer.serialize(
          TOPIC,
          AccountOpenedTest.newBuilder()
              .setEventId("7f1d6c4e-1b0c-4f6e-9a55-2f3b9a0e8c11")
              .setOccurredAt(Instant.parse("2026-12-01T09:00:00Z"))
              .setSchemaVersion(1)
              .setAccountId("acc_1")
              .setCurrency("EUR")
              .build());
    }
  }
}
