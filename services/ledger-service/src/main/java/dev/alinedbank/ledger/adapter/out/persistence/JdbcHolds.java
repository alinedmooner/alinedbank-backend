package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.HoldStore;
import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.HoldStatus;
import dev.alinedbank.platform.money.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Holds in {@code account_hold} and {@code account_hold_resolution}. A hold without a resolution is
 * active; its currency is its account's.
 */
@Repository
class JdbcHolds implements HoldStore {

  /** Columns of a hold with its status and currency. */
  private static final String SELECT_HOLD =
      """
      SELECT h.id, h.idempotency_key, h.account_id, h.amount_minor, a.currency_code, h.external_ref,
             h.placed_at, h.expires_at, r.outcome, r.capture_transaction_id
      FROM account_hold h
      JOIN ledger_account a ON a.id = h.account_id
      LEFT JOIN account_hold_resolution r ON r.hold_id = h.id
      """;

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the adapter.
   *
   * @param jdbc runs the statements
   */
  JdbcHolds(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean place(Hold hold) {
    return jdbc.sql(
                """
                INSERT INTO account_hold
                  (id, idempotency_key, account_id, amount_minor, external_ref, placed_at, expires_at)
                VALUES (:id, :key, :account, :amount, :externalRef, :placedAt, :expiresAt)
                ON CONFLICT (idempotency_key) DO NOTHING
                """)
            .param("id", hold.id())
            .param("key", hold.idempotencyKey())
            .param("account", hold.accountId())
            .param("amount", hold.amount().amountMinor())
            .param("externalRef", hold.externalRef(), Types.VARCHAR)
            .param("placedAt", utc(hold.placedAt()))
            .param("expiresAt", utc(hold.expiresAt()))
            .update()
        == 1;
  }

  @Override
  public Optional<Hold> find(UUID id) {
    return jdbc.sql(SELECT_HOLD + " WHERE h.id = ?")
        .param(id)
        .query((row, number) -> hold(row))
        .optional();
  }

  @Override
  public Optional<Hold> findByIdempotencyKey(String idempotencyKey) {
    return jdbc.sql(SELECT_HOLD + " WHERE h.idempotency_key = ?")
        .param(idempotencyKey)
        .query((row, number) -> hold(row))
        .optional();
  }

  @Override
  public void resolve(UUID holdId, HoldStatus outcome, @Nullable UUID captureTransactionId) {
    jdbc.sql(
            """
            INSERT INTO account_hold_resolution (hold_id, outcome, capture_transaction_id)
            VALUES (:hold, :outcome, :capture)
            """)
        .param("hold", holdId)
        .param("outcome", outcome.name())
        .param("capture", captureTransactionId, Types.OTHER)
        .update();
  }

  @Override
  public List<UUID> dueForExpiry(Instant now, int limit) {
    return jdbc.sql(
            """
            SELECT h.id FROM account_hold h
            WHERE h.expires_at <= :now
              AND NOT EXISTS (SELECT 1 FROM account_hold_resolution r WHERE r.hold_id = h.id)
            ORDER BY h.expires_at
            LIMIT :limit
            """)
        .param("now", utc(now))
        .param("limit", limit)
        .query((row, number) -> row.getObject("id", UUID.class))
        .list();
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

  /**
   * Maps a hold row.
   *
   * @param row the current row
   * @return the hold
   * @throws SQLException if a column cannot be read
   */
  private static Hold hold(ResultSet row) throws SQLException {
    String outcome = row.getString("outcome");
    return new Hold(
        row.getObject("id", UUID.class),
        row.getString("idempotency_key"),
        row.getObject("account_id", UUID.class),
        Money.of(row.getLong("amount_minor"), Currency.getInstance(row.getString("currency_code"))),
        row.getString("external_ref"),
        row.getObject("placed_at", OffsetDateTime.class).toInstant(),
        row.getObject("expires_at", OffsetDateTime.class).toInstant(),
        outcome == null ? HoldStatus.ACTIVE : HoldStatus.valueOf(outcome),
        row.getObject("capture_transaction_id", UUID.class));
  }
}
