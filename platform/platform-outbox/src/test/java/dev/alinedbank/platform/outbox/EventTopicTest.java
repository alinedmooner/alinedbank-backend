package dev.alinedbank.platform.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.events.AccountOpenedTest;
import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import io.confluent.kafka.schemaregistry.testutil.MockSchemaRegistry;
import java.nio.file.Path;
import java.util.List;
import org.apache.avro.Schema;
import org.junit.jupiter.api.Test;

/** Topic declarations and the start-up resolution of their schema ids. */
class EventTopicTest {

  @Test
  void topicNamesFollowTheConvention() {
    EventTopic topic = EventTopic.of("ledger.transaction-posted.v1", AccountOpenedTest.class, 6);

    assertThat(topic.subject()).isEqualTo("ledger.transaction-posted.v1-value");
    assertThat(topic.schema()).isEqualTo(AccountOpenedTest.getClassSchema());
    for (String name :
        new String[] {"ledger.transaction-posted", "Ledger.posted.v1", "ledger_posted.v1", "v1"}) {
      assertThatThrownBy(() -> EventTopic.of(name, AccountOpenedTest.class, 1))
          .as(name)
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> EventTopic.of("ledger.posted.v1", AccountOpenedTest.class, 0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aServiceDoesNotStartWhenItsSchemaIsNotRegistered() {
    List<EventTopic> topics =
        List.of(EventTopic.of("account.opened-test.v1", AccountOpenedTest.class, 1));

    assertThatThrownBy(() -> SchemaIds.resolve(topics, "mock://empty-registry"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("account.opened-test.v1-value");
  }

  @Test
  void resolvesTheIdOfEachDeclaredTopicAndNothingElse() throws Exception {
    int registered =
        MockSchemaRegistry.getClientForScope("event-topic-test")
            .register(
                "account.opened-test.v1-value", new AvroSchema(AccountOpenedTest.getClassSchema()));

    SchemaIds ids =
        SchemaIds.resolve(
            List.of(EventTopic.of("account.opened-test.v1", AccountOpenedTest.class, 1)),
            "mock://event-topic-test");

    assertThat(ids.of("account.opened-test.v1")).isEqualTo(registered);
    assertThatThrownBy(() -> ids.of("account.closed.v1"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("EventTopic");
  }

  @Test
  void findsASchemaRegisteredFromItsFileByItsGeneratedClass() throws Exception {
    // Deployments register the .avsc file; the generated class's copy carries Java-only
    // properties ("avro.java.string": "String") that the registered schema does not have.
    int registered =
        MockSchemaRegistry.getClientForScope("schema-from-file")
            .register(
                "account.opened-test.v1-value",
                new AvroSchema(
                    new Schema.Parser()
                        .parse(
                            Path.of("src", "test", "avro", "account-opened-test.avsc").toFile())));

    SchemaIds ids =
        SchemaIds.resolve(
            List.of(EventTopic.of("account.opened-test.v1", AccountOpenedTest.class, 1)),
            "mock://schema-from-file");

    assertThat(ids.of("account.opened-test.v1")).isEqualTo(registered);
  }
}
