package dev.alinedbank.platform.testsupport;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates a service's data dictionary in Markdown from its migrated database: an entity
 * relationship diagram (Mermaid); per table, its comment, columns, constraints, indexes and
 * triggers; and the schema's functions with their comments. Every service's schema test writes it
 * to {@code target/data-dictionary.md}; it is copied to the brain's {@code
 * backend/data/<service>/dictionary.md}.
 */
public final class DataDictionary {

  /** Not instantiable. */
  private DataDictionary() {}

  /**
   * Renders the dictionary of the connection's current schema.
   *
   * @param connection a connection whose current schema is the service's
   * @param service the service name, for the title
   * @return the Markdown document
   * @throws SQLException if the catalog cannot be read
   */
  public static String markdown(Connection connection, String service) throws SQLException {
    StringBuilder out = new StringBuilder();
    out.append("# Data dictionary · ").append(service).append("\n\n");
    out.append("Generated from the migrated database by the service's `SchemaIT`.")
        .append(" Do not edit by hand: change the migrations and regenerate.\n\n");
    out.append("## Relationships\n\n```mermaid\nerDiagram\n");
    for (String relation :
        strings(
            connection,
            """
            SELECT r.relname || ' ||--o{ ' || c.relname || ' : "' || string_agg(a.attname, ', ' ORDER BY k.ord) || '"'
            FROM pg_constraint con
            JOIN pg_class c ON c.oid = con.conrelid
            JOIN pg_namespace n ON n.oid = c.relnamespace
            JOIN pg_class r ON r.oid = con.confrelid
            CROSS JOIN LATERAL unnest(con.conkey) WITH ORDINALITY AS k (attnum, ord)
            JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum = k.attnum
            WHERE con.contype = 'f' AND n.nspname = current_schema()
            GROUP BY r.relname, c.relname, con.oid
            ORDER BY 1
            """)) {
      out.append("  ").append(relation).append('\n');
    }
    out.append("```\n");
    for (String table :
        strings(
            connection,
            """
            SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = current_schema() AND c.relkind = 'r'
              AND c.relname <> 'flyway_schema_history'
            ORDER BY c.relname
            """)) {
      table(connection, table, out);
    }
    List<String> functions =
        strings(
            connection,
            """
            SELECT '`' || p.proname || '(' || pg_get_function_identity_arguments(p.oid) || ')`: '
                   || coalesce(obj_description(p.oid, 'pg_proc'), 'No description.')
            FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
            WHERE n.nspname = current_schema()
              AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.objid = p.oid AND d.deptype = 'e')
            ORDER BY p.proname
            """);
    if (!functions.isEmpty()) {
      out.append("\n## Functions\n\n");
      functions.forEach(function -> out.append("- ").append(escape(function)).append('\n'));
    }
    return out.toString();
  }

  /**
   * Renders one table.
   *
   * @param connection the connection
   * @param table the table name
   * @param out where the Markdown is written
   * @throws SQLException if the catalog cannot be read
   */
  private static void table(Connection connection, String table, StringBuilder out)
      throws SQLException {
    out.append("\n## ").append(table).append("\n\n");
    String comment =
        first(connection, "SELECT obj_description(to_regclass(?)::oid, 'pg_class')", table);
    out.append(comment.isEmpty() ? "No description." : escape(comment)).append("\n\n");
    out.append("| Column | Type | Nullable | Default | Description |\n");
    out.append("|---|---|---|---|---|\n");
    try (PreparedStatement columns =
        connection.prepareStatement(
            """
            SELECT a.attname, format_type(a.atttypid, a.atttypmod), NOT a.attnotnull,
                   pg_get_expr(d.adbin, d.adrelid), col_description(a.attrelid, a.attnum)
            FROM pg_attribute a
            LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
            WHERE a.attrelid = to_regclass(?)::oid AND a.attnum > 0 AND NOT a.attisdropped
            ORDER BY a.attnum
            """)) {
      columns.setString(1, table);
      try (ResultSet rows = columns.executeQuery()) {
        while (rows.next()) {
          String defaultValue = rows.getString(4);
          String description = rows.getString(5);
          out.append("| `")
              .append(rows.getString(1))
              .append("` | `")
              .append(rows.getString(2))
              .append("` | ")
              .append(rows.getBoolean(3) ? "yes" : "no")
              .append(" | ")
              .append(defaultValue == null ? "—" : "`" + escape(defaultValue) + "`")
              .append(" | ")
              .append(description == null ? "" : escape(description))
              .append(" |\n");
        }
      }
    }
    list(
        connection,
        "Constraints",
        """
        SELECT '`' || conname || '`: `' || pg_get_constraintdef(oid) || '`'
        FROM pg_constraint WHERE conrelid = to_regclass(?)::oid ORDER BY conname
        """,
        table,
        out);
    list(
        connection,
        "Indexes",
        """
        SELECT '`' || indexname || '`: `' || indexdef || '`'
        FROM pg_indexes WHERE schemaname = current_schema() AND tablename = ? ORDER BY indexname
        """,
        table,
        out);
    list(
        connection,
        "Triggers",
        """
        SELECT '`' || tgname || '`: '
               || coalesce(obj_description(oid, 'pg_trigger'), 'No description.')
               || ' `' || pg_get_triggerdef(oid) || '`'
        FROM pg_trigger
        WHERE tgrelid = to_regclass(?)::oid AND NOT tgisinternal
        ORDER BY tgname
        """,
        table,
        out);
  }

  /**
   * Renders a bulleted list from a query, under a bold label.
   *
   * @param connection the connection
   * @param label the label
   * @param query the query, one item per row, with one parameter: the table
   * @param table the table name
   * @param out where the Markdown is written
   * @throws SQLException if the query fails
   */
  private static void list(
      Connection connection, String label, String query, String table, StringBuilder out)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(query)) {
      statement.setString(1, table);
      List<String> items = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          items.add(rows.getString(1));
        }
      }
      if (!items.isEmpty()) {
        out.append("\n").append(label).append(":\n\n");
        items.forEach(item -> out.append("- ").append(escape(item)).append('\n'));
      }
    }
  }

  /**
   * Reads the first column of every row.
   *
   * @param connection the connection
   * @param query the query
   * @return the values
   * @throws SQLException if the query fails
   */
  private static List<String> strings(Connection connection, String query) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery(query)) {
      while (rows.next()) {
        values.add(rows.getString(1));
      }
    }
    return values;
  }

  /**
   * Reads a single text value.
   *
   * @param connection the connection
   * @param query the query, with one parameter
   * @param parameter its value
   * @return the value, or an empty text
   * @throws SQLException if the query fails
   */
  private static String first(Connection connection, String query, String parameter)
      throws SQLException {
    try (PreparedStatement statement = connection.prepareStatement(query)) {
      statement.setString(1, parameter);
      try (ResultSet rows = statement.executeQuery()) {
        String value = rows.next() ? rows.getString(1) : null;
        return value == null ? "" : value;
      }
    }
  }

  /**
   * Escapes text for a Markdown table cell or list item.
   *
   * @param text the text
   * @return the text with pipes escaped and line breaks removed
   */
  private static String escape(String text) {
    return text.replace("|", "\\|").replace('\n', ' ');
  }
}
