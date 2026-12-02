package dev.alinedbank.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.testsupport.DataDictionary;
import dev.alinedbank.platform.testsupport.SchemaRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * customer-service's schema: it follows the schema rules; the KYC file (personal details, consents,
 * verifications and their decisions) is append-only; a verification is decided once; consents name
 * a legal document that exists. Writes the data dictionary.
 */
class SchemaIT extends CustomerIntegrationTest {

  @Test
  void followsTheSchemaRulesAndWritesItsDataDictionary() throws Exception {
    try (Connection owner = CustomerDatabase.asOwner()) {
      assertThat(SchemaRules.violations(owner)).isEmpty();
      Files.writeString(
          Path.of("target", "data-dictionary.md"), DataDictionary.markdown(owner, "customer"));
    }
  }

  @Test
  void theKycFileIsAppendOnly() throws Exception {
    UUID customer = UUID.randomUUID();
    UUID verification = UUID.randomUUID();
    try (Connection app = CustomerDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute("INSERT INTO customer (id, status) VALUES ('" + customer + "', 'PENDING_KYC')");
      sql.execute(
          "INSERT INTO identity_verification (id, customer_id, provider_session_id, started_at)"
              + " VALUES ('"
              + verification
              + "', '"
              + customer
              + "', 'kyc-"
              + verification
              + "', now())");
      sql.execute(
          "INSERT INTO identity_verification_decision (verification_id, outcome, decided_at)"
              + " VALUES ('"
              + verification
              + "', 'APPROVED', now())");
      assertThatThrownBy(() ->
              sql.execute(
                  "INSERT INTO identity_verification_decision (verification_id, outcome, decided_at)"
                      + " VALUES ('"
                      + verification
                      + "', 'REJECTED', now())"))
          .hasFieldOrPropertyWithValue("SQLState", "23505");
      assertThatThrownBy(() ->
              sql.execute(
                  "INSERT INTO consent (customer_id, document_type, document_version, accepted_at)"
                      + " VALUES ('"
                      + customer
                      + "', 'TERMS', '1999-01', now())"))
          .hasFieldOrPropertyWithValue("SQLState", "23503");
      assertThatThrownBy(
              () -> sql.execute("UPDATE identity_verification_decision SET outcome = 'REJECTED'"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() -> sql.execute("DELETE FROM personal_details"))
          .hasFieldOrPropertyWithValue("SQLState", "42501");
      assertThatThrownBy(() ->
              sql.execute("UPDATE customer SET status = 'GONE' WHERE id = '" + customer + "'"))
          .hasFieldOrPropertyWithValue("SQLState", "23514");
    }
  }
}
