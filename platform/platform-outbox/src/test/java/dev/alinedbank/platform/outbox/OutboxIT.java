package dev.alinedbank.platform.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.events.AccountOpenedTest;
import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.testutil.MockSchemaRegistry;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The outbox table, its migration and privileges, and the publisher, against a real PostgreSQL. The
 * schema registry is Confluent's in-memory mock; {@code OutboxToKafkaIT} uses a real one.
 */
@SpringBootTest(
    properties = {
      "alinedbank.outbox.schema-registry-url=mock://outbox-it",
      "alinedbank.outbox.retention=P7D",
      "spring.flyway.locations=classpath:db/platform/outbox",
      "spring.flyway.default-schema=ledger",
      "spring.flyway.schemas=ledger",
      "spring.flyway.create-schemas=false",
      "spring.kafka.admin.auto-create=false"
    })
class OutboxIT {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("ledger");

  @Autowired Outbox outbox;
  @Autowired OutboxPurger purger;
  @Autowired JdbcClient jdbc;
  @Autowired TransactionTemplate transactions;
  @Autowired OutboxTopics topics;

  @BeforeAll
  static void registerSchema() throws Exception {
    MockSchemaRegistry.getClientForScope("outbox-it")
        .register(
            OutboxTestApplication.TOPIC + "-value",
            new AvroSchema(AccountOpenedTest.getClassSchema()));
  }

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    POSTGRES.start();
    POSTGRES
        .database("ledger")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  @Test
  void anEventIsStoredInTheTransactionOfTheChangeItDescribes() {
    AccountOpenedTest event = event();

    transactions.executeWithoutResult(
        status -> outbox.publish(OutboxTestApplication.TOPIC, "acc_1", event));

    var row =
        jdbc.sql("SELECT topic, message_key, payload FROM outbox WHERE id = ?")
            .param(UUID.fromString(event.getEventId()))
            .query((rs, n) -> new Object[] {rs.getString(1), rs.getString(2), rs.getBytes(3)})
            .single();
    assertThat(row[0]).isEqualTo(OutboxTestApplication.TOPIC);
    assertThat(row[1]).isEqualTo("acc_1");
    assertThat(((byte[]) row[2])[0]).isZero();
  }

  @Test
  void anEventIsNeverStoredWithoutATransaction() {
    assertThatThrownBy(() -> outbox.publish(OutboxTestApplication.TOPIC, "acc_1", event()))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  @Test
  void aRolledBackChangeLeavesNoEvent() {
    AccountOpenedTest event = event();

    transactions.executeWithoutResult(status -> {
      outbox.publish(OutboxTestApplication.TOPIC, "acc_1", event);
      status.setRollbackOnly();
    });

    assertThat(countOf(event)).isZero();
  }

  @Test
  void refusesTopicsThatWereNotDeclared() {
    assertThatThrownBy(() ->
            transactions.executeWithoutResult(
                status -> outbox.publish("ledger.unknown.v1", "k", event())))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ledger.unknown.v1");
  }

  @Test
  void theAppRoleCanInsertAndPurgeButNeverRewriteAnEvent() throws Exception {
    ServiceDatabase ledger = POSTGRES.database("ledger");
    try (var app =
            DriverManager.getConnection(ledger.jdbcUrl(), ledger.appUser(), ledger.appPassword());
        var sql = app.createStatement()) {
      assertThatThrownBy(() -> sql.execute("UPDATE outbox SET message_key = 'x'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
    }
    try (var cdc =
            DriverManager.getConnection(ledger.jdbcUrl(), ledger.cdcUser(), ledger.cdcPassword());
        var sql = cdc.createStatement()) {
      sql.executeQuery("SELECT count(*) FROM outbox").close();
      assertThatThrownBy(() -> sql.execute("DELETE FROM outbox"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
    }
  }

  @Test
  void purgingRemovesOnlyEventsOlderThanTheRetention() throws Exception {
    AccountOpenedTest old = event();
    AccountOpenedTest recent = event();
    transactions.executeWithoutResult(status -> {
      outbox.publish(OutboxTestApplication.TOPIC, "acc_1", old);
      outbox.publish(OutboxTestApplication.TOPIC, "acc_1", recent);
    });
    ageAsOwner(old, "8 days");

    purger.purge();

    assertThat(countOf(old)).isZero();
    assertThat(countOf(recent)).isOne();
  }

  @Test
  void declaredTopicsAreCreatedWithTheirPartitionsAndConfiguredReplication() {
    NewTopic accountOpenedTopic = topics.newTopics().getFirst();
    assertThat(accountOpenedTopic.name()).isEqualTo(OutboxTestApplication.TOPIC);
    assertThat(accountOpenedTopic.numPartitions()).isEqualTo(3);
    assertThat(accountOpenedTopic.replicationFactor()).isEqualTo((short) 1);
    assertThat(accountOpenedTopic.configs()).containsEntry("min.insync.replicas", "1");
  }

  /** The app role may not rewrite events, so the test ages one as the owner. */
  private static void ageAsOwner(AccountOpenedTest event, String age) throws Exception {
    ServiceDatabase ledger = POSTGRES.database("ledger");
    try (var owner =
            DriverManager.getConnection(
                ledger.jdbcUrl(), ledger.ownerUser(), ledger.ownerPassword());
        var update =
            owner.prepareStatement(
                "UPDATE outbox SET created_at = now() - ?::interval WHERE id = ?")) {
      update.setString(1, age);
      update.setObject(2, UUID.fromString(event.getEventId()));
      update.executeUpdate();
    }
  }

  private long countOf(AccountOpenedTest event) {
    return jdbc.sql("SELECT count(*) FROM outbox WHERE id = ?")
        .param(UUID.fromString(event.getEventId()))
        .query(Long.class)
        .single();
  }

  private static AccountOpenedTest event() {
    return AccountOpenedTest.newBuilder()
        .setEventId(UUID.randomUUID().toString())
        .setOccurredAt(Instant.parse("2026-12-01T09:00:00Z").plus(Duration.ofSeconds(1)))
        .setSchemaVersion(1)
        .setAccountId("acc_1")
        .setCurrency("EUR")
        .build();
  }
}
