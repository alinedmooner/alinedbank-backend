package dev.alinedbank.platform.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.events.AccountOpenedTest;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.client.MockSchemaRegistryClient;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The outbox stores events in Schema Registry's wire format, so what Debezium copies to Kafka is
 * byte for byte what a Confluent producer would have sent.
 */
class AvroWireFormatTest {

  @Test
  void writesTheMagicByteTheSchemaIdAndTheAvroBinary() throws Exception {
    TrustedEventClasses.install();
    MockSchemaRegistryClient registry = new MockSchemaRegistryClient();
    int id =
        registry.register(
            "account.opened-test.v1-value", new AvroSchema(AccountOpenedTest.getClassSchema()));
    AccountOpenedTest event =
        AccountOpenedTest.newBuilder()
            .setEventId("7f1d6c4e-1b0c-4f6e-9a55-2f3b9a0e8c11")
            .setOccurredAt(Instant.parse("2026-12-01T09:00:00Z"))
            .setSchemaVersion(1)
            .setAccountId("acc_1")
            .setCurrency("EUR")
            .build();

    byte[] bytes = AvroWireFormat.write(id, event);

    assertThat(bytes[0]).isZero();
    assertThat(ByteBuffer.wrap(bytes, 1, 4).getInt()).isEqualTo(id);
    try (KafkaAvroDeserializer deserializer = new KafkaAvroDeserializer(registry)) {
      deserializer.configure(
          Map.of("schema.registry.url", "mock://unused", "specific.avro.reader", true), false);
      assertThat(deserializer.deserialize("account.opened-test.v1", bytes)).isEqualTo(event);
    }
  }
}
