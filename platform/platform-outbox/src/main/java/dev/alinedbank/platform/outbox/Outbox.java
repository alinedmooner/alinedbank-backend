package dev.alinedbank.platform.outbox;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.avro.specific.SpecificRecord;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes events by writing them to the service's {@code outbox} table, in the transaction of the
 * change they describe. Debezium streams the table to Kafka.
 */
public class Outbox {

  /** Writes to the outbox table. */
  private final JdbcClient jdbc;

  /** Schema ids of the declared topics. */
  private final SchemaIds schemaIds;

  /** Declared topics by name. */
  private final Map<String, EventTopic> topics;

  /** The trace of the current request. */
  private final TraceContext traces;

  /**
   * Creates the publisher.
   *
   * @param jdbc writes to the outbox table
   * @param schemaIds schema ids of the declared topics
   * @param topics the declared topics
   * @param traces the trace of the current request
   */
  Outbox(JdbcClient jdbc, SchemaIds schemaIds, List<EventTopic> topics, TraceContext traces) {
    this.jdbc = jdbc;
    this.schemaIds = schemaIds;
    this.topics =
        topics.stream()
            .collect(Collectors.toUnmodifiableMap(EventTopic::name, Function.identity()));
    this.traces = traces;
  }

  /**
   * Queues an event for its topic. Must run inside the transaction that makes the change the event
   * describes, so both commit or neither does.
   *
   * @param topic a declared topic
   * @param key the message key: the id of the aggregate, so its events stay in order
   * @param event the event; its {@code eventId} becomes the outbox row id and the {@code id} header
   * @throws org.springframework.transaction.IllegalTransactionStateException outside a transaction
   * @throws IllegalArgumentException if the topic is not declared or the event is of another type
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void publish(String topic, String key, SpecificRecord event) {
    EventTopic declared = topics.get(topic);
    if (declared == null || !declared.eventClass().isInstance(event)) {
      throw new IllegalArgumentException(
          "Topic " + topic + " is not declared for " + event.getClass().getSimpleName());
    }
    UUID eventId = eventIdOf(event);
    jdbc.sql(
            """
            INSERT INTO outbox (id, topic, message_key, payload, traceparent)
            VALUES (:id, :topic, :key, :payload, :traceparent)
            """)
        .param("id", eventId)
        .param("topic", topic)
        .param("key", key)
        .param("payload", AvroWireFormat.write(schemaIds.of(topic), event))
        .param("traceparent", traces.currentTraceparent())
        .update();
  }

  /**
   * Reads the {@code eventId} field every event schema has (see {@link EventSchemaRules}).
   *
   * @param event the event
   * @return its id
   * @throws IllegalArgumentException if the id is missing or not a UUID
   */
  private static UUID eventIdOf(SpecificRecord event) {
    var field = event.getSchema().getField("eventId");
    Object value = field == null ? null : event.get(field.pos());
    if (value == null) {
      throw new IllegalArgumentException(event.getSchema().getFullName() + " has no eventId");
    }
    return UUID.fromString(value.toString());
  }
}
