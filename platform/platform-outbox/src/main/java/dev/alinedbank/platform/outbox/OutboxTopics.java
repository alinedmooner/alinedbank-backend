package dev.alinedbank.platform.outbox;

import java.util.List;
import org.apache.kafka.clients.admin.NewTopic;

/**
 * The topics a service owns, as Kafka will create them: the declared partitions, and the
 * replication and minimum in-sync replicas from {@link OutboxProperties}.
 *
 * @param newTopics the topics to create
 */
public record OutboxTopics(List<NewTopic> newTopics) {

  /**
   * Copies the list.
   *
   * @param newTopics the topics to create
   */
  public OutboxTopics {
    newTopics = List.copyOf(newTopics);
  }
}
