package dev.alinedbank.platform.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.avro.AvroSchemaProvider;
import io.confluent.kafka.schemaregistry.client.SchemaRegistryClient;
import io.confluent.kafka.schemaregistry.client.SchemaRegistryClientFactory;
import io.confluent.kafka.schemaregistry.client.rest.exceptions.RestClientException;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.avro.Schema;

/**
 * The Schema Registry id of each declared topic's schema, resolved once at start-up.
 *
 * <p>The id is looked up for the exact schema compiled into the service, not registered: schemas
 * are registered from {@code schemas/} by the deployment, and a service whose schema is not there
 * must not start, because consumers could not read what it publishes.
 */
final class SchemaIds {

  /** Property the Avro compiler adds to string types for Java; not part of an event's contract. */
  private static final String JAVA_STRING = "avro.java.string";

  /** Reads and writes schemas as JSON trees. */
  private static final ObjectMapper JSON = new ObjectMapper();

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
   * Returns a schema as deployments register it, from its {@code .avsc} file: without the Java-only
   * property {@value #JAVA_STRING} that the Avro compiler adds to string types when it generates
   * {@code String} fields. The registry compares schemas exactly, so the generated copy would not
   * be found. The property changes nothing on the wire.
   *
   * @param schema the schema compiled into an event class
   * @return the same schema without Java-only properties
   */
  static Schema asRegistered(Schema schema) {
    try {
      JsonNode tree = JSON.readTree(schema.toString());
      removeJavaProperties(tree);
      return new Schema.Parser().parse(JSON.writeValueAsString(tree));
    } catch (JsonProcessingException impossible) {
      throw new IllegalStateException("Avro wrote a schema that is not JSON", impossible);
    }
  }

  /**
   * Removes {@value #JAVA_STRING} from a JSON tree, at every depth.
   *
   * @param node the tree
   */
  private static void removeJavaProperties(JsonNode node) {
    if (node instanceof ObjectNode object) {
      object.remove(JAVA_STRING);
    }
    node.forEach(SchemaIds::removeJavaProperties);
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
      return client.getId(topic.subject(), new AvroSchema(asRegistered(topic.schema())));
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
