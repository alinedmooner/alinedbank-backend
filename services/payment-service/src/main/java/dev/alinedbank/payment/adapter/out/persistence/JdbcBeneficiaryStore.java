package dev.alinedbank.payment.adapter.out.persistence;

import dev.alinedbank.payment.application.BeneficiaryStore;
import dev.alinedbank.payment.domain.AccountIdentifiers;
import dev.alinedbank.payment.domain.Beneficiary;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Beneficiaries in PostgreSQL ({@code beneficiary}). */
@Repository
class JdbcBeneficiaryStore implements BeneficiaryStore {

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the store.
   *
   * @param jdbc runs the statements
   */
  JdbcBeneficiaryStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<Beneficiary> list(UUID customer) {
    return jdbc.sql(
            "SELECT id, customer_id, beneficiary_name, identifier_kind, identifier_value, created_at"
                + " FROM beneficiary WHERE customer_id = ? ORDER BY beneficiary_name, id")
        .param(customer)
        .query((rs, n) ->
            new Beneficiary(
                rs.getObject("id", UUID.class),
                rs.getObject("customer_id", UUID.class),
                rs.getString("beneficiary_name"),
                AccountIdentifiers.parse(
                    rs.getString("identifier_kind"),
                    rs.getString("identifier_value"),
                    "identifier_value"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()))
        .list();
  }

  @Override
  public boolean save(Beneficiary beneficiary) {
    return jdbc.sql(
                """
                INSERT INTO beneficiary
                  (id, customer_id, beneficiary_name, identifier_kind, identifier_value, created_at)
                VALUES (:id, :customer, :name, :kind, :number, :at) ON CONFLICT DO NOTHING
                """)
            .param("id", beneficiary.id())
            .param("customer", beneficiary.customerId())
            .param("name", beneficiary.name())
            .param("kind", beneficiary.identifier().kind().name())
            .param("number", beneficiary.identifier().value())
            .param("at", OffsetDateTime.ofInstant(beneficiary.createdAt(), ZoneOffset.UTC))
            .update()
        == 1;
  }

  @Override
  public boolean delete(UUID customer, UUID id) {
    return jdbc.sql("DELETE FROM beneficiary WHERE id = ? AND customer_id = ?")
            .param(id)
            .param(customer)
            .update()
        == 1;
  }
}
