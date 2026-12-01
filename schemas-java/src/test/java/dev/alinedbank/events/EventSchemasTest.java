package dev.alinedbank.events;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.outbox.EventSchemaRules;
import dev.alinedbank.platform.outbox.EventTopic;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.apache.avro.Schema;
import org.apache.avro.specific.SpecificRecord;
import org.junit.jupiter.api.Test;

/**
 * Every schema in {@code schemas/} is an event of the topic its path names ({@code
 * schemas/<domain>/<event>.v<N>.avsc} is topic {@code <domain>.<event>.v<N>}), follows the event
 * rules services check at start-up, and is compiled into a class; so a broken schema fails the
 * build, not a deployment.
 */
class EventSchemasTest {

  private static final Path SCHEMAS = Path.of("..", "schemas");

  @Test
  void everySchemaIsAnEventOfTheTopicItsPathNames() throws Exception {
    List<Path> files = schemaFiles();

    assertThat(files).isNotEmpty();
    for (Path file : files) {
      Schema schema = new Schema.Parser().parse(file.toFile());
      String topic =
          SCHEMAS
              .relativize(file)
              .toString()
              .replace(File.separatorChar, '.')
              .replaceFirst("\\.avsc$", "");

      EventSchemaRules.check(schema);
      EventTopic.of(topic, Class.forName(schema.getFullName()).asSubclass(SpecificRecord.class), 1);
      assertThat(schema.getDoc()).as("doc of %s", file).contains("Topic " + topic);
    }
  }

  private static List<Path> schemaFiles() throws IOException {
    try (Stream<Path> walk = Files.walk(SCHEMAS)) {
      return walk.filter(path -> path.toString().endsWith(".avsc")).sorted().toList();
    }
  }
}
