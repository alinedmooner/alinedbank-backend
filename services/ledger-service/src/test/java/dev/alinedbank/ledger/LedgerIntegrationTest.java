package dev.alinedbank.ledger;

import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.testutil.MockSchemaRegistry;
import java.nio.file.Path;
import org.apache.avro.Schema;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of the ledger's integration tests. Every class shares one Spring context, with MockMvc,
 * against the one PostgreSQL container, so they reuse one application and one connection pool
 * instead of exhausting the database's connections. A posting waits up to 20 s for its accounts, so
 * the concurrency tests measure contention rather than time out. Events go to the outbox table,
 * with their schemas in an in-memory Schema Registry; no Kafka is needed.
 */
@SpringBootTest(
    properties = {
      "ledger.persistence.lock-timeout=20s",
      "alinedbank.outbox.schema-registry-url=mock://" + LedgerIntegrationTest.REGISTRY,
      "spring.kafka.admin.auto-create=false"
    })
@AutoConfigureMockMvc
abstract class LedgerIntegrationTest {

  /** Scope of the in-memory Schema Registry. */
  static final String REGISTRY = "ledger";

  /**
   * Registers the ledger's schemas, as a deployment does, and points the service at its database.
   */
  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) throws Exception {
    // As infra/schema-registry/register-schemas.sh does: the .avsc files of schemas/.
    MockSchemaRegistry.getClientForScope(REGISTRY)
        .register(
            "ledger.entry-posted.v1-value",
            new AvroSchema(
                new Schema.Parser()
                    .parse(
                        Path.of("..", "..", "schemas", "ledger", "entry-posted.v1.avsc")
                            .toFile())));
    LedgerDatabase.register(registry);
  }
}
