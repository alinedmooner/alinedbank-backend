package dev.alinedbank.platform.testsupport;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * The rules every service's schema follows, checked against the migrated database rather than the
 * migration files, so nothing a migration does escapes them. Applies to the connection's current
 * schema and ignores Flyway's history table.
 *
 * <ul>
 *   <li>Every table has a primary key and a comment; every column has a comment.
 *   <li>Every foreign key has an index starting with its columns.
 *   <li>Instants are {@code timestamptz}; amounts in minor units ({@code *_minor}) are {@code
 *       bigint}; no {@code money}, {@code real} or {@code double precision} columns.
 *   <li>No PostgreSQL enum types: lookup tables or {@code CHECK} constraints instead.
 *   <li>Every function and trigger has a comment, since they carry rules a reader of the tables
 *       would otherwise miss. Functions that belong to an extension are ignored.
 * </ul>
 */
public final class SchemaRules {

  /** Tables of the schema, Flyway's excluded. */
  private static final String TABLES =
      """
      SELECT c.oid, c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
      WHERE n.nspname = current_schema() AND c.relkind = 'r'
        AND c.relname <> 'flyway_schema_history'
      """;

  /** Not instantiable. */
  private SchemaRules() {}

  /**
   * Lists every broken rule.
   *
   * @param connection a connection whose current schema is the service's
   * @return one sentence per violation, sorted; empty when the schema follows every rule
   * @throws SQLException if the catalog cannot be read
   */
  public static List<String> violations(Connection connection) throws SQLException {
    List<String> found = new ArrayList<>();
    collect(
        connection,
        "SELECT t.relname || ' has no primary key' FROM ("
            + TABLES
            + ") t WHERE NOT EXISTS"
            + " (SELECT 1 FROM pg_constraint p WHERE p.conrelid = t.oid AND p.contype = 'p')",
        found);
    collect(
        connection,
        "SELECT t.relname || ' has no comment' FROM ("
            + TABLES
            + ") t WHERE obj_description(t.oid, 'pg_class') IS NULL",
        found);
    collect(
        connection,
        "SELECT t.relname || '.' || a.attname || ' has no comment' FROM ("
            + TABLES
            + ") t JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum > 0 AND NOT a.attisdropped"
            + " WHERE col_description(t.oid, a.attnum) IS NULL",
        found);
    collect(
        connection,
        """
        SELECT c.relname || '.' || string_agg(a.attname, ',' ORDER BY k.ord)
               || ' references ' || r.relname || ' without an index'
        FROM pg_constraint con
        JOIN pg_class c ON c.oid = con.conrelid
        JOIN pg_namespace n ON n.oid = c.relnamespace
        JOIN pg_class r ON r.oid = con.confrelid
        CROSS JOIN LATERAL unnest(con.conkey) WITH ORDINALITY AS k (attnum, ord)
        JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum = k.attnum
        WHERE con.contype = 'f' AND n.nspname = current_schema()
          AND NOT EXISTS (
            SELECT 1 FROM pg_index i
            WHERE i.indrelid = c.oid
              AND (string_to_array(i.indkey::text, ' ')::int2[])[1:cardinality(con.conkey)]
                  = con.conkey)
        GROUP BY c.relname, r.relname, con.oid
        """,
        found);
    collect(
        connection,
        typeRule(
            "format_type(a.atttypid, a.atttypmod) = 'timestamp without time zone'",
            "' is a timestamp without time zone: use timestamptz'"),
        found);
    collect(
        connection,
        typeRule(
            "format_type(a.atttypid, a.atttypmod) IN ('double precision', 'real', 'money')",
            "' is ' || format_type(a.atttypid, a.atttypmod)"
                + " || ': use bigint minor units or numeric'"),
        found);
    collect(
        connection,
        typeRule(
            "a.attname LIKE '%\\_minor' AND format_type(a.atttypid, a.atttypmod) <> 'bigint'",
            "' holds minor units but is ' || format_type(a.atttypid, a.atttypmod)"
                + " || ', not bigint'"),
        found);
    collect(
        connection,
        """
        SELECT 'enum type ' || t.typname || ': use a lookup table or a CHECK constraint'
        FROM pg_type t JOIN pg_namespace n ON n.oid = t.typnamespace
        WHERE t.typtype = 'e' AND n.nspname = current_schema()
        """,
        found);
    collect(
        connection,
        """
        SELECT 'function ' || p.proname || ' has no comment'
        FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
        WHERE n.nspname = current_schema() AND obj_description(p.oid, 'pg_proc') IS NULL
          AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.objid = p.oid AND d.deptype = 'e')
        """,
        found);
    collect(
        connection,
        """
        SELECT 'trigger ' || t.tgname || ' on ' || c.relname || ' has no comment'
        FROM pg_trigger t
        JOIN pg_class c ON c.oid = t.tgrelid
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE NOT t.tgisinternal AND n.nspname = current_schema()
          AND obj_description(t.oid, 'pg_trigger') IS NULL
        """,
        found);
    return found.stream().sorted().toList();
  }

  /**
   * Builds a query that reports columns matching a condition.
   *
   * @param condition SQL condition on {@code a} (pg_attribute)
   * @param message SQL expression appended to {@code table.column}
   * @return the query
   */
  private static String typeRule(String condition, String message) {
    return "SELECT t.relname || '.' || a.attname || "
        + message
        + " FROM ("
        + TABLES
        + ") t JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum > 0 AND NOT a.attisdropped"
        + " WHERE "
        + condition;
  }

  /**
   * Runs a query whose rows are violations and adds them to the list.
   *
   * @param connection the connection
   * @param query the query, one violation per row in its first column
   * @param found where violations are collected
   * @throws SQLException if the query fails
   */
  private static void collect(Connection connection, String query, List<String> found)
      throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery(query)) {
      while (rows.next()) {
        found.add(rows.getString(1));
      }
    }
  }
}
