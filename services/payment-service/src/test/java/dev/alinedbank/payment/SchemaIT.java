package dev.alinedbank.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.testsupport.DataDictionary;
import dev.alinedbank.platform.testsupport.SchemaRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import org.junit.jupiter.api.Test;

/**
 * payment-service's schema: it follows the schema rules, keeps each rail message once, and keeps a
 * receipt consistent with its outcome; receipts are never changed. Writes the data dictionary.
 */
class SchemaIT extends PaymentIntegrationTest {

  private static final String INSERT =
      "INSERT INTO inbound_transfer (scheme, message_id, creditor_identifier, amount_minor,"
          + " currency_code, debtor_name, received_at, status, reason_code, account_ref,"
          + " ledger_transaction_id) VALUES ('SEPA', '%s', 'ES80', 100, 'EUR', 'Acme', now(), '%s',"
          + " %s, %s, %s)";

  @Test
  void followsTheSchemaRulesAndWritesItsDataDictionary() throws Exception {
    try (Connection owner = PaymentDatabase.asOwner()) {
      assertThat(SchemaRules.violations(owner)).isEmpty();
      Files.writeString(
          Path.of("target", "data-dictionary.md"), DataDictionary.markdown(owner, "payment"));
    }
  }

  @Test
  void aMessageIsKeptOnceAndAReceiptMatchesItsOutcome() throws Exception {
    try (Connection app = PaymentDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute(INSERT.formatted("s-1", "REJECTED", "'AC01'", "NULL", "NULL"));
      assertThatThrownBy(
              () -> sql.execute(INSERT.formatted("s-1", "REJECTED", "'AC01'", "NULL", "NULL")))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
      assertThatThrownBy(
              () -> sql.execute(INSERT.formatted("s-2", "ACCEPTED", "'AC01'", "NULL", "NULL")))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      assertThatThrownBy(
              () -> sql.execute(INSERT.formatted("s-3", "REJECTED", "NULL", "NULL", "NULL")))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      assertThatThrownBy(
              () -> sql.execute(INSERT.formatted("s-4", "REJECTED", "'bad'", "NULL", "NULL")))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      sql.execute(
          INSERT.formatted("s-5", "ACCEPTED", "NULL", "gen_random_uuid()", "gen_random_uuid()"));
      assertThatThrownBy(() -> sql.execute("UPDATE inbound_transfer SET status = 'REJECTED'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("DELETE FROM inbound_transfer"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
    }
  }
}
