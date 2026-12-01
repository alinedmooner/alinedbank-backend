package dev.alinedbank.platform.outbox;

import io.confluent.kafka.schemaregistry.avro.AvroSchema;
import java.io.IOException;
import java.nio.file.Path;
import org.apache.avro.Schema;

/** The test event's schema as a deployment registers it: parsed from its .avsc file. */
final class RegisteredSchemas {

  private RegisteredSchemas() {}

  static AvroSchema accountOpenedTest() throws IOException {
    return new AvroSchema(
        new Schema.Parser()
            .parse(Path.of("src", "test", "avro", "account-opened-test.avsc").toFile()));
  }
}
