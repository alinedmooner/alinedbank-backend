package dev.alinedbank.platform.outbox;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.events.AccountOpenedTest;
import org.apache.avro.Schema;
import org.junit.jupiter.api.Test;

/** Every event carries the same metadata, so consumers can deduplicate, order and evolve them. */
class EventSchemaRulesTest {

  @Test
  void acceptsASchemaWithTheRequiredMetadata() {
    assertThatCode(() -> EventSchemaRules.check(AccountOpenedTest.getClassSchema()))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsSchemasWithoutTheMetadataEveryEventNeeds() {
    String[][] cases = {
      {
        "no eventId",
        schema("dev.alinedbank.events", "\"doc\": \"x\",", FIELDS.replace("eventId", "id"))
      },
      {
        "occurredAt without timestamp-millis",
        schema(
            "dev.alinedbank.events",
            "\"doc\": \"x\",",
            FIELDS.replace(
                "{\"type\": \"long\", \"logicalType\": \"timestamp-millis\"}", "\"long\""))
      },
      {
        "no schemaVersion",
        schema(
            "dev.alinedbank.events", "\"doc\": \"x\",", FIELDS.replace("schemaVersion", "version"))
      },
      {"another namespace", schema("com.example", "\"doc\": \"x\",", FIELDS)},
      {"no documentation", schema("dev.alinedbank.events", "", FIELDS)}
    };
    for (String[] testCase : cases) {
      Schema schema = new Schema.Parser().parse(testCase[1]);
      assertThatThrownBy(() -> EventSchemaRules.check(schema))
          .as(testCase[0])
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  private static final String FIELDS =
      """
      {"name": "eventId", "type": "string"},
      {"name": "occurredAt", "type": {"type": "long", "logicalType": "timestamp-millis"}},
      {"name": "schemaVersion", "type": "int"}
      """;

  private static String schema(String namespace, String doc, String fields) {
    return """
    {"type": "record", "name": "Something", "namespace": "%s", %s "fields": [%s]}
    """
        .formatted(namespace, doc, fields);
  }
}
