package dev.alinedbank.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.testsupport.DataDictionary;
import dev.alinedbank.platform.testsupport.SchemaRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The ledger's migrated schema: it follows the schema rules, holds the reference data and the
 * system accounts, and its constraints and privileges protect it. Writes the data dictionary to
 * {@code target/data-dictionary.md} for the brain.
 */
@SpringBootTest
class SchemaIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Test
  void followsTheSchemaRulesAndWritesItsDataDictionary() throws Exception {
    try (Connection owner = LedgerDatabase.asOwner()) {
      assertThat(SchemaRules.violations(owner)).isEmpty();
      Files.writeString(
          Path.of("target", "data-dictionary.md"), DataDictionary.markdown(owner, "ledger"));
    }
  }

  @Test
  void holdsTheReferenceData() throws SQLException {
    assertThat(column("SELECT code FROM currency ORDER BY code"))
        .containsExactly("EUR", "MXN", "USD");
    assertThat(column("SELECT code || ':' || normal_side FROM account_class ORDER BY code"))
        .containsExactly("ASSET:D", "EQUITY:C", "EXPENSE:D", "INCOME:C", "LIABILITY:C");
    assertThat(
            column("SELECT code || ':' || class_code FROM account_purpose WHERE code = 'CUSTOMER'"))
        .containsExactly("CUSTOMER:LIABILITY");
  }

  @Test
  void opensTheSystemAccountsOfEveryOperatingCurrency() throws SQLException {
    assertThat(
            column(
                "SELECT code FROM ledger_account WHERE currency_code = 'EUR' AND owner_ref IS NULL ORDER BY code"))
        .containsExactly(
            "EUR.CAPITAL",
            "EUR.CLEARING",
            "EUR.FEE_INCOME",
            "EUR.INTEREST_EXPENSE",
            "EUR.INTEREST_INCOME",
            "EUR.NOSTRO",
            "EUR.RECONCILIATION",
            "EUR.SUSPENSE");
    assertThat(
            column(
                "SELECT count(*) FROM ledger_account WHERE currency_code = 'MXN' AND owner_ref IS NULL"))
        .containsExactly("8");
    assertThat(
            column(
                "SELECT count(*) FROM ledger_account WHERE code LIKE 'EUR.%' AND owner_ref IS NOT NULL"))
        .containsExactly("0");
  }

  @Test
  void aCustomerAccountNeedsAnOwnerAndASystemAccountMustNotHaveOne() throws SQLException {
    try (Connection app = LedgerDatabase.asApp();
        Statement sql = app.createStatement()) {
      assertThatThrownBy(() ->
              sql.execute(
                  "INSERT INTO ledger_account (id, code, purpose_code, currency_code)"
                      + " VALUES (gen_random_uuid(), 'CUS.X', 'CUSTOMER', 'EUR')"))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      assertThatThrownBy(() ->
              sql.execute(
                  "INSERT INTO ledger_account (id, code, purpose_code, currency_code, owner_ref)"
                      + " VALUES (gen_random_uuid(), 'EUR.X', 'SUSPENSE', 'EUR', gen_random_uuid())"))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      assertThatThrownBy(() ->
              sql.execute(
                  "INSERT INTO ledger_account (id, code, purpose_code, currency_code, owner_ref)"
                      + " VALUES (gen_random_uuid(), 'CUS.Y', 'CUSTOMER', 'XXX', gen_random_uuid())"))
          .hasFieldOrPropertyWithValue("SQLState", "23503");
    }
  }

  @Test
  void anOwnerHasOneLedgerAccount() throws SQLException {
    try (Connection app = LedgerDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute(
          "INSERT INTO ledger_account (id, code, purpose_code, currency_code, owner_ref) VALUES"
              + " (gen_random_uuid(), 'CUS.11111111', 'CUSTOMER', 'EUR', '11111111-1111-4111-8111-111111111111')");
      assertThatThrownBy(() ->
              sql.execute(
                  "INSERT INTO ledger_account (id, code, purpose_code, currency_code, owner_ref) VALUES"
                      + " (gen_random_uuid(), 'CUS.11111112', 'CUSTOMER', 'EUR',"
                      + " '11111111-1111-4111-8111-111111111111')"))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
    }
  }

  @Test
  void theServiceMayChangeAnAccountsStatusAndLimitButNothingElse() throws SQLException {
    try (Connection app = LedgerDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute("UPDATE ledger_account SET status = 'BLOCKED' WHERE code = 'EUR.SUSPENSE'");
      sql.execute("UPDATE ledger_account SET status = 'OPEN' WHERE code = 'EUR.SUSPENSE'");
      assertThatThrownBy(() ->
              sql.execute(
                  "UPDATE ledger_account SET currency_code = 'MXN' WHERE code = 'EUR.SUSPENSE'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(
              () -> sql.execute("DELETE FROM ledger_account WHERE code = 'EUR.SUSPENSE'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("UPDATE currency SET minor_unit = 3 WHERE code = 'EUR'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() ->
              sql.execute("UPDATE ledger_account SET status = 'GONE' WHERE code = 'EUR.SUSPENSE'"))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
    }
  }

  private static List<String> column(String query) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Connection app = LedgerDatabase.asApp();
        Statement sql = app.createStatement();
        var rows = sql.executeQuery(query)) {
      while (rows.next()) {
        values.add(rows.getString(1));
      }
    }
    return values;
  }
}
