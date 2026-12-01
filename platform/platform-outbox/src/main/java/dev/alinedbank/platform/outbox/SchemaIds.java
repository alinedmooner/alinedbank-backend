package dev.alinedbank.platform.outbox;

import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.avro.AvroSchemaProvider;
import io.confluent.kafka.schemaregistry.client.SchemaRegistryClient;
import io.confluent.kafka.schemaregistry.client.SchemaRegistryClientFactory;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The Schema Registry id of each declared topic's schema, resolved once at start-up.
 *
 * <p>The id is looked up for the exact schema compiled into the service, not registered: schemas
 * are registered from {@code schemas/} by the deployment, and a service whose schema is not there
 * must not start, because consumers could not read what it publishes.
 */
final class SchemaIds {

  /** Schema id per topic name. */
  private final Map<String, Integer> idsByTopic;

  /**
   * Holds resolved ids.
   *
   * @param idsByTopic schema id per topic name
   */
  private SchemaIds(Map<String, Integer> idsByTopic) {
    this.idsByTopic = Map.copyOf(idsByTopic);
  }

  /**
   * Checks every topic's schema and resolves its id.
   *
   * @param topics the declared topics
   * @param registryUrl Schema Registry's URL, or {@code mock://<scope>}
   * @return the ids
   * @throws IllegalStateException if a schema is not registered or the registry cannot be reached
   * @throws IllegalArgumentException if a schema breaks {@link EventSchemaRules}
   */
  static SchemaIds resolve(List<EventTopic> topics, String registryUrl) {
    SchemaRegistryClient client =
        SchemaRegistryClientFactory.newClient(
            List.of(registryUrl), 100, List.of(new AvroSchemaProvider()), Map.of(), Map.of());
    return new SchemaIds(
        topics.stream().collect(Collectors.toMap(EventTopic::name, topic -> idOf(client, topic))));
  }

  /**
   * Returns the schema id of a topic.
   *
   * @param topic the topic name
   * @return the id
   * @throws IllegalArgumentException if the topic was not declared
   */
  int of(String topic) {
    Integer id = idsByTopic.get(topic);
    if (id == null) {
      throw new IllegalArgumentException(
          "Topic " + topic + " is not declared; add an EventTopic bean for it");
    }
    return id;
  }

  /**
   * Checks a topic's schema and looks up its id.
   *
   * @param client the registry client
   * @param topic the topic
   * @return the id of the exact schema under the topic's subject
   */
  private static int idOf(SchemaRegistryClient client, EventTopic topic) {
    EventSchemaRules.check(topic.schema());
    try {
      return client.getId(topic.subject(), new AvroSchema(topic.schema()));
    } catch (IOException | RestClientException failure) {
      throw new IllegalStateException(
          "The schema of "
              + topic.name()
              + " is not registered under "
              + topic.subject()
              + " in Schema Registry, or the registry is unreachable",
          failure);
    }
  }
}
