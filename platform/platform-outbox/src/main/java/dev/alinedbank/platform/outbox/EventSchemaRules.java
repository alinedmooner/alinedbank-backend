package dev.alinedbank.platform.outbox;

import org.apache.avro.LogicalType;
import org.apache.avro.LogicalTypes;
import org.apache.avro.Schema;
import org.jspecify.annotations.Nullable;

/**
 * Rules every event schema follows. Services check them at start-up for each declared topic, and
 * the schemas-java module checks every schema in {@code schemas/} at build time.
 *
 * <ul>
 *   <li>Namespace {@code dev.alinedbank.events} and a {@code doc} that says what happened and what
 *       the topic key is.
 *   <li>{@code eventId} ({@code string}, a UUID): consumers deduplicate on it.
 *   <li>{@code occurredAt} ({@code long}, {@code timestamp-millis}): when the change happened.
 *   <li>{@code schemaVersion} ({@code int}): which version of the schema produced the event.
 * </ul>
 */
public final class EventSchemaRules {

  /** Namespace of every event schema. */
  static final String NAMESPACE = "dev.alinedbank.events";

  /** Not instantiable. */
  private EventSchemaRules() {}

  /**
   * Checks a schema.
   *
   * @param schema the event schema
   * @throws IllegalArgumentException naming the first rule the schema breaks
   */
  public static void check(Schema schema) {
    String name = schema.getFullName();
    if (!NAMESPACE.equals(schema.getNamespace())) {
      throw new IllegalArgumentException(name + " must be in the namespace " + NAMESPACE);
    }
    if (schema.getDoc() == null || schema.getDoc().isBlank()) {
      throw new IllegalArgumentException(name + " must document what happened and its topic key");
    }
    requireField(schema, "eventId", Schema.Type.STRING, null);
    requireField(schema, "occurredAt", Schema.Type.LONG, LogicalTypes.timestampMillis());
    requireField(schema, "schemaVersion", Schema.Type.INT, null);
  }

  /**
   * Fails unless the schema has a field of the given type.
   *
   * @param schema the event schema
   * @param field the field name
   * @param type the required Avro type
   * @param logicalType the required logical type, or {@code null} for none
   */
  private static void requireField(
      Schema schema, String field, Schema.Type type, @Nullable LogicalType logicalType) {
    Schema.Field found = schema.getField(field);
    boolean matches =
        found != null
            && found.schema().getType() == type
            && (logicalType == null || logicalType.equals(found.schema().getLogicalType()));
    if (!matches) {
      throw new IllegalArgumentException(
          schema.getFullName()
              + " must have a field "
              + field
              + " of type "
              + type.getName()
              + (logicalType == null ? "" : " (" + logicalType.getName() + ")"));
    }
  }
}
