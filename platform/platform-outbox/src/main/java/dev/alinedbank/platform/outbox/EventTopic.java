package dev.alinedbank.platform.outbox;

import java.util.regex.Pattern;
import org.apache.avro.Schema;
import org.apache.avro.specific.SpecificData;
import org.apache.avro.specific.SpecificRecord;

/**
 * A topic a service owns and publishes one kind of event to. Declared as a bean; the platform
 * creates the topic, checks the event's schema and resolves its id in Schema Registry.
 *
 * @param name the topic, {@code <domain>.<event-in-kebab-case>.v<N>}, for example {@code
 *     ledger.transaction-posted.v1}
 * @param eventClass the Avro class generated from the event's schema
 * @param partitions the number of partitions; events with the same key keep their order
 */
public record EventTopic(String name, Class<? extends SpecificRecord> eventClass, int partitions) {

  /** Shape of a topic name. */
  private static final Pattern NAME =
      Pattern.compile("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)*\\.v[0-9]+");

  /**
   * Checks the name and the partition count.
   *
   * @param name the topic
   * @param eventClass the event class
   * @param partitions the number of partitions
   * @throws IllegalArgumentException if the name does not follow the convention or partitions is
   *     not positive
   */
  public EventTopic {
    if (!NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "Topic names are <domain>.<event-kebab-case>.v<N>, not " + name);
    }
    if (partitions < 1) {
      throw new IllegalArgumentException("A topic needs at least one partition: " + name);
    }
  }

  /**
   * Declares a topic.
   *
   * @param name the topic
   * @param eventClass the Avro class of its events
   * @param partitions the number of partitions
   * @return the declaration
   */
  public static EventTopic of(
      String name, Class<? extends SpecificRecord> eventClass, int partitions) {
    return new EventTopic(name, eventClass, partitions);
  }

  /**
   * Returns the schema of the topic's events.
   *
   * @return the schema compiled into the event class
   */
  public Schema schema() {
    return SpecificData.get().getSchema(eventClass);
  }

  /**
   * Returns the Schema Registry subject of the topic's values.
   *
   * @return {@code <topic>-value}, Confluent's topic name strategy
   */
  public String subject() {
    return name + "-value";
  }
}
