package dev.alinedbank.platform.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.alinedbank.events.AccountOpenedTest;
import dev.alinedbank.platform.testsupport.ContainerImages;
import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.client.CachedSchemaRegistryClient;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

/**
 * The whole path of an event: published in a database transaction, read from the write-ahead log by
 * Debezium with the connector template Compose uses, routed to its topic with its key and headers,
 * and readable by a Confluent consumer with the real Schema Registry.
 */
@SpringBootTest(
    properties = {
      "spring.flyway.locations=classpath:db/platform/outbox",
      "spring.flyway.default-schema=ledger",
      "spring.flyway.schemas=ledger",
      "spring.flyway.create-schemas=false"
    })
class OutboxToKafkaIT {

  private static final Network NETWORK = Network.newNetwork();

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("ledger");

  private static final KafkaContainer KAFKA =
      new KafkaContainer(ContainerImages.KAFKA).withNetwork(NETWORK).withListener("kafka:19092");

  private static final GenericContainer<?> SCHEMA_REGISTRY =
      new GenericContainer<>(ContainerImages.SCHEMA_REGISTRY)
          .withNetwork(NETWORK)
          .withExposedPorts(8081)
          .withEnv("SCHEMA_REGISTRY_HOST_NAME", "schema-registry")
          .withEnv("SCHEMA_REGISTRY_LISTENERS", "http://0.0.0.0:8081")
          .withEnv("SCHEMA_REGISTRY_KAFKASTORE_BOOTSTRAP_SERVERS", "PLAINTEXT://kafka:19092")
          .waitingFor(Wait.forHttp("/subjects").forStatusCode(200));

  private static final GenericContainer<?> CONNECT =
      new GenericContainer<>(ContainerImages.DEBEZIUM_CONNECT)
          .withNetwork(NETWORK)
          .withExposedPorts(8083)
          .withEnv("BOOTSTRAP_SERVERS", "kafka:19092")
          .withEnv("GROUP_ID", "outbox-it")
          .withEnv("CONFIG_STORAGE_TOPIC", "_connect-configs")
          .withEnv("OFFSET_STORAGE_TOPIC", "_connect-offsets")
          .withEnv("STATUS_STORAGE_TOPIC", "_connect-status")
          .withEnv("CONFIG_STORAGE_REPLICATION_FACTOR", "1")
          .withEnv("OFFSET_STORAGE_REPLICATION_FACTOR", "1")
          .withEnv("STATUS_STORAGE_REPLICATION_FACTOR", "1")
          .waitingFor(Wait.forHttp("/connectors").forStatusCode(200))
          .withStartupTimeout(Duration.ofMinutes(3));

  private static final HttpClient HTTP = HttpClient.newHttpClient();

  @Autowired Outbox outbox;
  @Autowired TransactionTemplate transactions;

  @DynamicPropertySource
  static void stack(DynamicPropertyRegistry registry) throws Exception {
    POSTGRES.withNetwork(NETWORK).withNetworkAliases("postgres").start();
    KAFKA.start();
    SCHEMA_REGISTRY.start();
    CONNECT.start();

    String registryUrl =
        "http://" + SCHEMA_REGISTRY.getHost() + ":" + SCHEMA_REGISTRY.getMappedPort(8081);
    new CachedSchemaRegistryClient(registryUrl, 10)
        .register(
            OutboxTestApplication.TOPIC + "-value",
            new AvroSchema(AccountOpenedTest.getClassSchema()));

    registry.add("alinedbank.outbox.schema-registry-url", () -> registryUrl);
    registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    POSTGRES
        .database("ledger")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  @Test
  void aPublishedEventReachesItsTopicWithItsKeyAndHeaders() throws Exception {
    registerConnector(POSTGRES.database("ledger"));
    AccountOpenedTest event =
        AccountOpenedTest.newBuilder()
            .setEventId(UUID.randomUUID().toString())
            .setOccurredAt(Instant.parse("2026-12-01T09:00:00Z"))
            .setSchemaVersion(1)
            .setAccountId("acc_42")
            .setCurrency("EUR")
            .build();

    transactions.executeWithoutResult(
        status -> outbox.publish(OutboxTestApplication.TOPIC, "acc_42", event));

    ConsumerRecord<String, Object> received = consumeOne();
    assertThat(received.key()).isEqualTo("acc_42");
    assertThat(received.value()).isEqualTo(event);
    assertThat(header(received, "id")).isEqualTo(event.getEventId());
    assertThat(header(received, "traceparent")).isEqualTo(OutboxTestApplication.TRACEPARENT);
  }

  private static void registerConnector(ServiceDatabase database) throws Exception {
    String template =
        new ClassPathResource("alinedbank/connect/outbox-connector.json")
            .getContentAsString(StandardCharsets.UTF_8);
    String config =
        template
            .replace("{{SERVICE}}", "ledger")
            .replace("{{DATABASE_HOST}}", "postgres")
            .replace("{{CDC_PASSWORD}}", database.cdcPassword())
            .replace("{{REPLICATION_FACTOR}}", "1");
    String connect = "http://" + CONNECT.getHost() + ":" + CONNECT.getMappedPort(8083);
    HttpResponse<String> created =
        HTTP.send(
            HttpRequest.newBuilder(URI.create(connect + "/connectors/ledger-outbox/config"))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(config))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(created.statusCode()).as(created.body()).isBetween(200, 201);
    await()
        .atMost(Duration.ofMinutes(1))
        .until(() ->
            HTTP.send(
                    HttpRequest.newBuilder(URI.create(connect + "/connectors/ledger-outbox/status"))
                        .build(),
                    HttpResponse.BodyHandlers.ofString())
                .body()
                .matches("(?s).*\"tasks\":\\[\\{\"id\":0,\"state\":\"RUNNING\".*"));
  }

  private static ConsumerRecord<String, Object> consumeOne() {
    String registryUrl =
        "http://" + SCHEMA_REGISTRY.getHost() + ":" + SCHEMA_REGISTRY.getMappedPort(8081);
    try (KafkaConsumer<String, Object> consumer =
        new KafkaConsumer<>(
            Map.of(
                "bootstrap.servers",
                KAFKA.getBootstrapServers(),
                "schema.registry.url",
                registryUrl,
                "specific.avro.reader",
                true),
            new StringDeserializer(),
            avroDeserializer(registryUrl))) {
      List<TopicPartition> partitions =
          consumer.partitionsFor(OutboxTestApplication.TOPIC).stream()
              .map(info -> new TopicPartition(info.topic(), info.partition()))
              .toList();
      consumer.assign(partitions);
      consumer.seekToBeginning(partitions);
      List<ConsumerRecord<String, Object>> records = new ArrayList<>();
      await()
          .atMost(Duration.ofMinutes(1))
          .until(() -> {
            consumer.poll(Duration.ofMillis(500)).forEach(records::add);
            return !records.isEmpty();
          });
      return records.getFirst();
    }
  }

  private static KafkaAvroDeserializer avroDeserializer(String registryUrl) {
    KafkaAvroDeserializer deserializer = new KafkaAvroDeserializer();
    deserializer.configure(
        Map.of("schema.registry.url", registryUrl, "specific.avro.reader", true), false);
    return deserializer;
  }

  private static String header(ConsumerRecord<String, Object> record, String name) {
    var header = record.headers().lastHeader(name);
    return header == null ? "" : new String(header.value(), StandardCharsets.UTF_8);
  }
}
