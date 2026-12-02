package dev.alinedbank.platform.testsupport;

import org.testcontainers.utility.DockerImageName;

/**
 * Container images used by integration tests, in one place so tests and Docker Compose run the same
 * versions and Renovate updates them together.
 */
public final class ContainerImages {

  /**
   * PostgreSQL. Version 18 rather than 19 until Debezium supports 19 for logical decoding of the
   * outbox.
   */
  public static final DockerImageName POSTGRES = DockerImageName.parse("postgres:18.7");

  /** Kafka in KRaft mode, native image for fast start-up. Matches kafka-clients 4.4. */
  public static final DockerImageName KAFKA = DockerImageName.parse("apache/kafka-native:4.4.0");

  /** Confluent Schema Registry for Avro schemas. */
  public static final DockerImageName SCHEMA_REGISTRY =
      DockerImageName.parse("confluentinc/cp-schema-registry:8.4.1");

  /** Kafka Connect with the Debezium connectors, which streams outbox tables to Kafka. */
  public static final DockerImageName DEBEZIUM_CONNECT =
      DockerImageName.parse("quay.io/debezium/connect:3.7.1.Final");

  /** Keycloak, the OAuth 2.1 / OpenID Connect authorization server. */
  public static final DockerImageName KEYCLOAK =
      DockerImageName.parse("quay.io/keycloak/keycloak:26.8.2");

  /** Valkey, where the BFF keeps its sessions; it speaks Redis's protocol. */
  public static final DockerImageName VALKEY = DockerImageName.parse("valkey/valkey:9.2.1-alpine");

  /** Not instantiable. */
  private ContainerImages() {}
}
