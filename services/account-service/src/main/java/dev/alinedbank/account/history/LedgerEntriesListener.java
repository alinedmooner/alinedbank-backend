package dev.alinedbank.account.history;

import dev.alinedbank.events.EntryPosted;
import dev.alinedbank.platform.messaging.IdempotentEvents;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code ledger.entry-posted.v1}: each event is projected once, in the transaction that
 * marks it processed; a record that cannot be applied goes to the dead-letter topic.
 */
@Component
class LedgerEntriesListener {

  /** The consumer's name in {@code processed_event}. */
  private static final String CONSUMER = "account-history";

  /** Runs each event once. */
  private final IdempotentEvents events;

  /** The projection. */
  private final MovementProjection projection;

  /**
   * Creates the listener.
   *
   * @param events runs each event once
   * @param projection the projection
   */
  LedgerEntriesListener(IdempotentEvents events, MovementProjection projection) {
    this.events = events;
    this.projection = projection;
  }

  /**
   * Projects one record.
   *
   * @param record the record, keyed by the ledger account
   */
  @KafkaListener(id = CONSUMER, topics = HistoryTopics.ENTRY_POSTED)
  void on(ConsumerRecord<String, byte[]> record) {
    events.handle(CONSUMER, record, EntryPosted.class, projection::record);
  }
}
