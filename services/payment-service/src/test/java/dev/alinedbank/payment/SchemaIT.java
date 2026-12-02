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

  private static final String PAYMENT =
      "INSERT INTO outgoing_payment (id, customer_id, request_hash, debtor_account_id,"
          + " debtor_ledger_account_id, creditor_name, creditor_identifier_kind,"
          + " creditor_identifier_value, creditor_account_id, creditor_ledger_account_id,"
          + " amount_minor, currency_code, rail_code, end_to_end_id, hold_id, created_at)"
          + " VALUES ('%s', gen_random_uuid(), 'h', gen_random_uuid(), gen_random_uuid(), 'Luis',"
          + " 'IBAN', 'ES9121000418450200051332', gen_random_uuid(), gen_random_uuid(), %d, 'EUR',"
          + " '%s', '%s', gen_random_uuid(), now())";

  @Test
  void aBeneficiaryIsSavedOncePerAccountAndMayBeDeleted() throws Exception {
    String insert =
        "INSERT INTO beneficiary (id, customer_id, beneficiary_name, identifier_kind,"
            + " identifier_value, created_at) VALUES (gen_random_uuid(),"
            + " '11111111-1111-4111-8111-111111111111', 'Luis', '%s', '%s', now())";
    try (Connection app = PaymentDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute(insert.formatted("IBAN", "ES9121000418450200051332"));
      assertThatThrownBy(() -> sql.execute(insert.formatted("IBAN", "ES9121000418450200051332")))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
      assertThatThrownBy(() -> sql.execute(insert.formatted("BIC", "X")))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      sql.execute(
          "DELETE FROM beneficiary WHERE customer_id = '11111111-1111-4111-8111-111111111111'");
    }
  }

  @Test
  void aPaymentIsImmutableAndItsStatusesOnlyGrow() throws Exception {
    String id = java.util.UUID.randomUUID().toString();
    try (Connection app = PaymentDatabase.asApp();
        Statement sql = app.createStatement()) {
      assertThatThrownBy(() -> sql.execute(PAYMENT.formatted(id, 0, "sepa-instant", "E2E-0")))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      assertThatThrownBy(() -> sql.execute(PAYMENT.formatted(id, 100, "swift", "E2E-0")))
          .hasFieldOrPropertyWithValue("SQLState", "23503");
      sql.execute(PAYMENT.formatted(id, 100, "sepa-instant", "E2E-" + id.substring(0, 8)));
      String change =
          "INSERT INTO payment_status_change (payment_id, change_no, status, changed_at)"
              + " VALUES ('"
              + id
              + "', %d, '%s', now())";
      sql.execute(change.formatted(1, "PENDING_AUTHORISATION"));
      assertThatThrownBy(() -> sql.execute(change.formatted(1, "SETTLED")))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
      assertThatThrownBy(() -> sql.execute(change.formatted(2, "LOST")))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
      sql.execute(
          "INSERT INTO payment_authorisation (payment_id, code_digest, expires_at, max_attempts)"
              + " VALUES ('"
              + id
              + "', 'd', now(), 3)");
      sql.execute(
          "INSERT INTO payment_authorisation_attempt (payment_id, attempt_no, succeeded,"
              + " attempted_at) VALUES ('"
              + id
              + "', 1, false, now())");
      assertThatThrownBy(() -> sql.execute("UPDATE outgoing_payment SET amount_minor = 1"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("DELETE FROM payment_status_change"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(
              () -> sql.execute("UPDATE payment_authorisation_attempt SET succeeded = true"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
    }
  }
}
