package dev.alinedbank.platform.messaging;

import java.util.regex.Pattern;

/**
 * A topic a service consumes. Declared as a bean so the platform creates its dead-letter topic,
 * {@code <topic>.dlt}, which belongs to the consumer, not to the producer.
 *
 * @param name the consumed topic, {@code <domain>.<event-kebab-case>.v<N>}
 */
public record ConsumedTopic(String name) {

  /** Shape of a topic name. */
  private static final Pattern NAME =
      Pattern.compile("[a-z][a-z0-9-]*(\\.[a-z][a-z0-9-]*)*\\.v[0-9]+");

  /** Suffix of dead-letter topics. */
  static final String DEAD_LETTER_SUFFIX = ".dlt";

  /**
   * Checks the name.
   *
   * @param name the consumed topic
   * @throws IllegalArgumentException if the name does not follow the convention
   */
  public ConsumedTopic {
    if (!NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "Topic names are <domain>.<event-kebab-case>.v<N>, not " + name);
    }
  }

  /**
   * Declares a consumed topic.
   *
   * @param name the topic
   * @return the declaration
   */
  public static ConsumedTopic of(String name) {
    return new ConsumedTopic(name);
  }

  /**
   * Returns the topic where records of this topic that could not be applied are kept.
   *
   * @return {@code <topic>.dlt}
   */
  public String deadLetterTopic() {
    return name + DEAD_LETTER_SUFFIX;
  }
}
