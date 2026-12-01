package dev.alinedbank.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The schema rules every service checks against its migrated database, and the data dictionary
 * generated from it.
 */
class SchemaRulesIT {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("good", "bad");

  @BeforeAll
  static void createSchemas() throws SQLException {
    POSTGRES.start();
    execute(
        "good",
        """
        CREATE TABLE currency (
          code text PRIMARY KEY,
          minor_unit smallint NOT NULL
        );
        COMMENT ON TABLE currency IS 'ISO 4217 currencies.';
        COMMENT ON COLUMN currency.code IS 'Alphabetic code.';
        COMMENT ON COLUMN currency.minor_unit IS 'Number of minor digits.';
        CREATE TABLE account (
          id uuid PRIMARY KEY,
          currency_code text NOT NULL REFERENCES currency (code),
          overdraft_minor bigint NOT NULL,
          opened_at timestamptz NOT NULL
        );
        CREATE INDEX account_currency_code ON account (currency_code);
        COMMENT ON TABLE account IS 'Accounts.';
        COMMENT ON COLUMN account.id IS 'Identifier.';
        COMMENT ON COLUMN account.currency_code IS 'Currency of the account.';
        COMMENT ON COLUMN account.overdraft_minor IS 'Overdraft limit in minor units.';
        COMMENT ON COLUMN account.opened_at IS 'When it was opened.';
        CREATE FUNCTION refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          RAISE EXCEPTION 'append-only';
        END
        $$;
        COMMENT ON FUNCTION refuse_change() IS 'Refuses any change.';
        CREATE TRIGGER account_append_only BEFORE UPDATE OR DELETE ON account
          FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
        COMMENT ON TRIGGER account_append_only ON account IS 'Accounts are never changed.';
        """);
    execute(
        "bad",
        """
        CREATE TYPE status AS ENUM ('OPEN', 'CLOSED');
        CREATE TABLE currency (code text PRIMARY KEY);
        CREATE TABLE account (
          id uuid,
          currency_code text REFERENCES currency (code),
          balance_minor integer,
          rate double precision,
          opened_at timestamp,
          state status
        );
        COMMENT ON TABLE account IS 'Accounts.';
        CREATE FUNCTION touch() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN
          RETURN NEW;
        END
        $$;
        CREATE TRIGGER account_touch BEFORE UPDATE ON account
          FOR EACH ROW EXECUTE FUNCTION touch();
        """);
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void aSchemaThatFollowsTheRulesHasNoViolations() throws SQLException {
    try (Connection good = owner("good")) {
      assertThat(SchemaRules.violations(good)).isEmpty();
    }
  }

  @Test
  void everyBrokenRuleIsReported() throws SQLException {
    try (Connection bad = owner("bad")) {
      assertThat(SchemaRules.violations(bad))
          .contains(
              "account has no primary key",
              "currency has no comment",
              "currency.code has no comment",
              "account.id has no comment",
              "account.currency_code references currency without an index",
              "account.balance_minor holds minor units but is integer, not bigint",
              "account.rate is double precision: use bigint minor units or numeric",
              "account.opened_at is a timestamp without time zone: use timestamptz",
              "enum type status: use a lookup table or a CHECK constraint",
              "function touch has no comment",
              "trigger account_touch on account has no comment");
    }
  }

  @Test
  void theDataDictionaryDescribesEveryTableColumnAndRelation() throws SQLException {
    try (Connection good = owner("good")) {
      String dictionary = DataDictionary.markdown(good, "good");

      assertThat(dictionary)
          .startsWith("# Data dictionary · good")
          .contains("## account")
          .contains("Accounts.")
          .contains("| `currency_code` | `text` | no |")
          .contains("Currency of the account.")
          .contains("`account_pkey`")
          .contains("```mermaid")
          .contains("currency ||--o{ account")
          .contains("Triggers:")
          .contains("`account_append_only`: Accounts are never changed.")
          .contains("FOR EACH STATEMENT EXECUTE FUNCTION refuse_change()");
    }
  }

  private static Connection owner(String service) throws SQLException {
    ServiceDatabase database = POSTGRES.database(service);
    return DriverManager.getConnection(
        database.jdbcUrl(), database.ownerUser(), database.ownerPassword());
  }

  private static void execute(String service, String sql) throws SQLException {
    try (Connection connection = owner(service);
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }
}
