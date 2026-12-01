package dev.alinedbank.platform.messaging;

import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import java.util.Map;
import org.apache.avro.specific.SpecificRecord;
import org.jspecify.annotations.Nullable;

/**
 * Decodes record values written in Schema Registry's wire format into the generated event classes.
 * The writer's schema is fetched once per schema id and cached by Confluent's deserializer.
 */
final class EventDecoder implements AutoCloseable {

  /** Confluent's deserializer, configured to return generated classes. */
  private final KafkaAvroDeserializer deserializer;

  /**
   * Creates the decoder.
   *
   * @param schemaRegistryUrl Schema Registry, or {@code mock://<scope>} in tests
   */
  EventDecoder(String schemaRegistryUrl) {
    deserializer = new KafkaAvroDeserializer();
    deserializer.configure(
        Map.of("schema.registry.url", schemaRegistryUrl, "specific.avro.reader", true), false);
  }

  /**
   * Decodes a record value.
   *
   * @param <T> the expected event type
   * @param topic the topic the record came from
   * @param value the record value
   * @param type the expected event class
   * @return the event
   * @throws PoisonEventException if the value is missing, not in the wire format, or not a {@code
   *     type}
   */
  <T extends SpecificRecord> T decode(String topic, byte @Nullable [] value, Class<T> type) {
    if (value == null) {
      throw new PoisonEventException("A record of " + topic + " has no value", null);
    }
    Object decoded;
    try {
      decoded = deserializer.deserialize(topic, value);
    } catch (RuntimeException failure) {
      throw new PoisonEventException("A record of " + topic + " is not a readable event", failure);
    }
    if (!type.isInstance(decoded)) {
      throw new PoisonEventException(
          "A record of " + topic + " is not a " + type.getSimpleName(), null);
    }
    return type.cast(decoded);
  }

  @Override
  public void close() {
    deserializer.close();
  }
}
