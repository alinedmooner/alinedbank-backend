package dev.alinedbank.payment.adapter.out.persistence;

import dev.alinedbank.payment.application.PaymentStore;
import dev.alinedbank.payment.domain.AccountIdentifiers;
import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.OutgoingPayment;
import dev.alinedbank.payment.domain.OwnedAccount;
import dev.alinedbank.payment.domain.PaymentRecord;
import dev.alinedbank.payment.domain.PaymentRecord.Authorisation;
import dev.alinedbank.platform.money.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Payments in PostgreSQL: the order ({@code outgoing_payment}), its statuses ({@code
 * payment_status_change}) and its authorisation ({@code payment_authorisation} and its attempts).
 * Every write is an insert.
 */
@Repository
class JdbcPaymentStore implements PaymentStore {

  /** Reads a payment with its latest status and its attempts. */
  private static final String SELECT =
      """
      SELECT p.*, a.code_digest, a.expires_at, a.max_attempts,
             s.change_no, s.status, s.reason,
             (SELECT changed_at FROM payment_status_change c
              WHERE c.payment_id = p.id AND c.status = 'SETTLED') AS settled_at,
             (SELECT count(*) FROM payment_authorisation_attempt t
              WHERE t.payment_id = p.id) AS attempts,
             (SELECT count(*) FROM payment_authorisation_attempt t
              WHERE t.payment_id = p.id AND NOT t.succeeded) AS failed_attempts
      FROM outgoing_payment p
      JOIN payment_authorisation a ON a.payment_id = p.id
      JOIN LATERAL (SELECT change_no, status, reason FROM payment_status_change c
                    WHERE c.payment_id = p.id ORDER BY change_no DESC LIMIT 1) s ON true
      WHERE p.id = ?
      """;

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the store.
   *
   * @param jdbc runs the statements
   */
  JdbcPaymentStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<PaymentRecord> find(UUID id) {
    return jdbc.sql(SELECT).param(id).query((rs, n) -> payment(rs)).optional();
  }

  @Override
  public boolean create(OutgoingPayment order, String binding, Instant expiresAt, int maxAttempts) {
    boolean created =
        jdbc.sql(
                    """
                    INSERT INTO outgoing_payment
                      (id, customer_id, request_hash, debtor_account_id, debtor_ledger_account_id,
                       creditor_name, creditor_identifier_kind, creditor_identifier_value,
                       creditor_account_id, creditor_ledger_account_id, amount_minor, currency_code,
                       rail_code, remittance_information, end_to_end_id, hold_id, created_at)
                    VALUES (:id, :customer, :hash, :debtor, :debtorLedger, :creditorName, :kind,
                            :number, :creditor, :creditorLedger, :amount, :currency, :rail,
                            :remittance, :endToEnd, :hold, :at)
                    ON CONFLICT DO NOTHING
                    """)
                .param("id", order.id())
                .param("customer", order.customerId())
                .param("hash", order.requestHash())
                .param("debtor", order.debtor().accountId())
                .param("debtorLedger", order.debtor().ledgerAccountId())
                .param("creditorName", order.creditorName())
                .param("kind", order.creditorIdentifier().kind().name())
                .param("number", order.creditorIdentifier().value())
                .param("creditor", order.creditor().accountId())
                .param("creditorLedger", order.creditor().ledgerAccountId())
                .param("amount", order.amount().amountMinor())
                .param("currency", order.amount().currency().getCurrencyCode())
                .param("rail", order.rail())
                .param("remittance", order.remittanceInformation(), Types.VARCHAR)
                .param("endToEnd", order.endToEndId())
                .param("hold", order.holdId())
                .param("at", utc(order.createdAt()))
                .update()
            == 1;
    if (created) {
      jdbc.sql(
              "INSERT INTO payment_authorisation (payment_id, code_digest, expires_at, max_attempts)"
                  + " VALUES (?, ?, ?, ?)")
          .params(order.id(), binding, utc(expiresAt), maxAttempts)
          .update();
      changeStatus(order.id(), 1, "CREATED", null, order.createdAt());
      changeStatus(order.id(), 2, PaymentRecord.PENDING_AUTHORISATION, null, order.createdAt());
    }
    return created;
  }

  @Override
  public void lock(UUID id) {
    jdbc.sql("SELECT pg_advisory_xact_lock(?)")
        .param(id.getMostSignificantBits() ^ id.getLeastSignificantBits())
        .query()
        .singleRow();
  }

  @Override
  public void recordAttempt(UUID id, int attemptNo, boolean succeeded, Instant at) {
    jdbc.sql(
            "INSERT INTO payment_authorisation_attempt (payment_id, attempt_no, succeeded,"
                + " attempted_at) VALUES (?, ?, ?, ?)")
        .params(id, attemptNo, succeeded, utc(at))
        .update();
  }

  @Override
  public boolean changeStatus(
      UUID id, int changeNo, String status, @Nullable String reason, Instant at) {
    return jdbc.sql(
                """
                INSERT INTO payment_status_change (payment_id, change_no, status, reason, changed_at)
                VALUES (:id, :changeNo, :status, :reason, :at) ON CONFLICT DO NOTHING
                """)
            .param("id", id)
            .param("changeNo", changeNo)
            .param("status", status)
            .param("reason", reason, Types.VARCHAR)
            .param("at", utc(at))
            .update()
        == 1;
  }

  /**
   * Maps a row.
   *
   * @param rs the row
   * @return the payment
   * @throws SQLException if a column cannot be read
   */
  private static PaymentRecord payment(ResultSet rs) throws SQLException {
    Currency currency = Currency.getInstance(rs.getString("currency_code"));
    UUID customer = rs.getObject("customer_id", UUID.class);
    OutgoingPayment order =
        new OutgoingPayment(
            rs.getObject("id", UUID.class),
            customer,
            rs.getString("request_hash"),
            new OwnedAccount(
                rs.getObject("debtor_account_id", UUID.class),
                customer,
                rs.getObject("debtor_ledger_account_id", UUID.class),
                currency,
                "ACTIVE"),
            rs.getString("creditor_name"),
            AccountIdentifiers.parse(
                rs.getString("creditor_identifier_kind"),
                rs.getString("creditor_identifier_value"),
                "creditor_identifier_value"),
            new CreditedAccount(
                rs.getObject("creditor_account_id", UUID.class),
                rs.getObject("creditor_ledger_account_id", UUID.class),
                currency,
                "ACTIVE"),
            Money.of(rs.getLong("amount_minor"), currency),
            rs.getString("rail_code"),
            rs.getString("remittance_information"),
            rs.getString("end_to_end_id"),
            rs.getObject("hold_id", UUID.class),
            instant(rs, "created_at"));
    Instant settledAt =
        rs.getObject("settled_at", OffsetDateTime.class) == null ? null : instant(rs, "settled_at");
    return new PaymentRecord(
        order,
        rs.getString("status"),
        rs.getInt("change_no"),
        rs.getString("reason"),
        settledAt,
        new Authorisation(
            rs.getString("code_digest"),
            instant(rs, "expires_at"),
            rs.getInt("max_attempts"),
            rs.getInt("attempts"),
            rs.getInt("failed_attempts")));
  }

  /**
   * Reads an instant.
   *
   * @param rs the row
   * @param column the column
   * @return the instant
   * @throws SQLException if it cannot be read
   */
  private static Instant instant(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, OffsetDateTime.class).toInstant();
  }

  /**
   * Converts an instant for PostgreSQL.
   *
   * @param instant the instant
   * @return the same instant at UTC
   */
  private static OffsetDateTime utc(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
