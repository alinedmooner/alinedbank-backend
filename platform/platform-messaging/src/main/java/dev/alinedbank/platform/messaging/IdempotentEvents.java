package dev.alinedbank.platform.messaging;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Applies an event at most once per consumer. Listeners call {@link #handle} with the raw record:
 *
 * <pre>{@code
 * @KafkaListener(id = "account-history", topics = "ledger.transaction-posted.v1")
 * void on(ConsumerRecord<String, byte[]> record) {
 *   events.handle("account-history", record, TransactionPosted.class, this::apply);
 * }
 * }</pre>
 *
 * <p>The record is decoded first; then, in one transaction, a marker {@code (consumer, eventId)} is
 * inserted and the effect runs. If the marker already exists the event was applied before and
 * nothing happens. If the effect fails, the marker is rolled back with it, so a retry applies the
 * event again from scratch.
 */
public class IdempotentEvents {

  /** Logger of skipped duplicates. */
  private static final Logger log = LoggerFactory.getLogger(IdempotentEvents.class);

  /** Shape of a consumer name. */
  private static final Pattern CONSUMER = Pattern.compile("[a-z][a-z0-9-]*");

  /** Decodes record values. */
  private final EventDecoder decoder;

  /** Writes markers. */
  private final JdbcClient jdbc;

  /** Opens the transaction shared by the marker and the effect. */
  private final TransactionTemplate transactions;

  /**
   * Creates the handler.
   *
   * @param decoder decodes record values
   * @param jdbc writes markers
   * @param transactions opens the transaction shared by the marker and the effect
   */
  IdempotentEvents(EventDecoder decoder, JdbcClient jdbc, TransactionTemplate transactions) {
    this.decoder = decoder;
    this.jdbc = jdbc;
    this.transactions = transactions;
  }

  /**
   * Applies an event unless this consumer already applied it.
   *
   * @param <T> the event type
   * @param consumer the consumer's name, kebab case, unique within the service
   * @param record the record as consumed
   * @param type the expected event class
   * @param effect what applying the event means; runs inside the transaction
   * @throws PoisonEventException if the record is not a readable {@code type}
   * @throws IllegalArgumentException if the consumer name is not kebab case
   */
  public <T extends SpecificRecord> void handle(
      String consumer, ConsumerRecord<String, byte[]> record, Class<T> type, Consumer<T> effect) {
    if (!CONSUMER.matcher(consumer).matches()) {
      throw new IllegalArgumentException("Consumer names are kebab case: " + consumer);
    }
    T event = decoder.decode(record.topic(), record.value(), type);
    UUID eventId = eventIdOf(event, record.topic());
    transactions.executeWithoutResult(status -> {
      int inserted =
          jdbc.sql(
                  """
                  INSERT INTO processed_event (consumer, event_id, topic)
                  VALUES (:consumer, :eventId, :topic)
                  ON CONFLICT (consumer, event_id) DO NOTHING
                  """)
              .param("consumer", consumer)
              .param("eventId", eventId)
              .param("topic", record.topic())
              .update();
      if (inserted == 0) {
        log.debug("{} already applied event {} from {}", consumer, eventId, record.topic());
        return;
      }
      effect.accept(event);
    });
  }

  /**
   * Reads the {@code eventId} every event schema has.
   *
   * @param event the event
   * @param topic the topic, for the error message
   * @return the event id
   * @throws PoisonEventException if the id is missing or not a UUID
   */
  private static UUID eventIdOf(SpecificRecord event, String topic) {
    var field = event.getSchema().getField("eventId");
    Object value = field == null ? null : event.get(field.pos());
    try {
      if (value == null) {
        throw new IllegalArgumentException("missing eventId");
      }
      return UUID.fromString(value.toString());
    } catch (IllegalArgumentException invalid) {
      throw new PoisonEventException("An event of " + topic + " has no valid eventId", invalid);
    }
  }
}
