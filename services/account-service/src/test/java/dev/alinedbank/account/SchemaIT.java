package dev.alinedbank.account;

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

/**
 * The account service's migrated schema: it follows the schema rules, holds its markets and
 * products, and protects identifiers and ledger links. Writes the data dictionary for the brain.
 */
class SchemaIT extends AccountIntegrationTest {

  @Test
  void followsTheSchemaRulesAndWritesItsDataDictionary() throws Exception {
    try (Connection owner = AccountDatabase.asOwner()) {
      assertThat(SchemaRules.violations(owner)).isEmpty();
      Files.writeString(
          Path.of("target", "data-dictionary.md"), DataDictionary.markdown(owner, "account"));
    }
  }

  @Test
  void holdsTheMarketsAndTheirProducts() throws SQLException {
    assertThat(
            column(
                "SELECT code || ':' || currency_code || ':' || identifier_kind FROM market ORDER BY code"))
        .containsExactly("ES:EUR:IBAN", "MX:MXN:CLABE");
    assertThat(
            column(
                "SELECT code || ':' || type_code || ':' || market_code FROM product ORDER BY code"))
        .containsExactly(
            "ES_CURRENT:CURRENT:ES",
            "ES_SAVINGS:SAVINGS:ES",
            "MX_CURRENT:CURRENT:MX",
            "MX_SAVINGS:SAVINGS:MX");
  }

  @Test
  void identifiersAndLedgerAccountsAreUniqueAndAccountsAreNeverDeleted() throws SQLException {
    String insert =
        "INSERT INTO account (id, customer_ref, product_code, identifier, ledger_account_id, opened_on)"
            + " VALUES (gen_random_uuid(), gen_random_uuid(), 'ES_CURRENT', '%s', '%s', current_date)";
    try (Connection app = AccountDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute(
          insert.formatted("ES0000000000000000000001", "00000000-0000-4000-8000-000000000001"));
      assertThatThrownBy(() ->
              sql.execute(
                  insert.formatted(
                      "ES0000000000000000000001", "00000000-0000-4000-8000-000000000002")))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
      assertThatThrownBy(() ->
              sql.execute(
                  insert.formatted(
                      "ES0000000000000000000002", "00000000-0000-4000-8000-000000000001")))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
      assertThatThrownBy(() -> sql.execute("DELETE FROM account"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("UPDATE account SET identifier = 'X'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("UPDATE account SET status = 'GONE'"))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
    }
  }

  private static List<String> column(String query) throws SQLException {
    List<String> values = new ArrayList<>();
    try (Connection app = AccountDatabase.asApp();
        Statement sql = app.createStatement();
        var rows = sql.executeQuery(query)) {
      while (rows.next()) {
        values.add(rows.getString(1));
      }
    }
    return values;
  }
}
