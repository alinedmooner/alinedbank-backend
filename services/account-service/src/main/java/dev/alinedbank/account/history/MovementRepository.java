package dev.alinedbank.account.history;

import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Movements in the {@code movement} table. Their currency comes from the account's product, their
 * description from {@code movement_description} (the type's code when undescribed), their dates
 * from the market's time zone, and their status from whether a reversal of them exists.
 */
@Repository
class MovementRepository {

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc runs the statements
   */
  MovementRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Stores a movement, unless its ledger entry is already stored.
   *
   * @param movement the movement
   */
  void insert(Movement movement) {
    jdbc.sql(
            """
            INSERT INTO movement
              (account_id, transaction_id, line_number, transaction_type, direction, amount_minor,
               balance_after_minor, reference, reverses_transaction_id, booked_at, effective_at)
            VALUES (:account, :transaction, :line, :type, :direction, :amount, :balance, :reference,
                    :reverses, :bookedAt, :effectiveAt)
            ON CONFLICT (account_id, transaction_id, line_number) DO NOTHING
            """)
        .param("account", movement.accountId())
        .param("transaction", movement.transactionId())
        .param("line", movement.lineNumber())
        .param("type", movement.transactionType())
        .param("direction", movement.direction())
        .param("amount", movement.amountMinor())
        .param("balance", movement.balanceAfterMinor())
        .param("reference", movement.reference(), Types.VARCHAR)
        .param("reverses", movement.reversesTransactionId(), Types.OTHER)
        .param("bookedAt", utc(movement.bookedAt()))
        .param("effectiveAt", utc(movement.effectiveAt()))
        .update();
  }

  /**
   * Lists an account's movements, newest first.
   *
   * @param accountId the account
   * @param filter which movements
   * @param after the movement to continue after, or {@code null} for the first page
   * @param limit the most to return
   * @return the movements
   */
  List<MovementView> page(
      UUID accountId, MovementFilter filter, @Nullable Position after, int limit) {
    StringBuilder where = new StringBuilder("m.account_id = :account");
    List<String> names = new ArrayList<>();
    List<Object> values = new ArrayList<>();
    if (filter.from() != null) {
      where.append(" AND (m.booked_at AT TIME ZONE mk.time_zone)::date >= :from");
      names.add("from");
      values.add(filter.from());
    }
    if (filter.to() != null) {
      where.append(" AND (m.booked_at AT TIME ZONE mk.time_zone)::date <= :to");
      names.add("to");
      values.add(filter.to());
    }
    if (filter.direction() != null) {
      where.append(" AND m.direction = :direction");
      names.add("direction");
      values.add(filter.direction().name());
    }
    if (filter.text() != null && !filter.text().isBlank()) {
      where.append(
          " AND (coalesce(d.description, m.transaction_type) ILIKE :text"
              + " OR m.reference ILIKE :text)");
      names.add("text");
      values.add("%" + filter.text().replace("%", "\\%").replace("_", "\\_") + "%");
    }
    if (after != null) {
      where.append(
          " AND (m.booked_at, m.transaction_id, m.line_number)"
              + " < (:afterBooked, :afterTransaction, :afterLine)");
      names.add("afterBooked");
      values.add(utc(after.bookedAt()));
      names.add("afterTransaction");
      values.add(after.transactionId());
      names.add("afterLine");
      values.add(after.lineNumber());
    }
    JdbcClient.StatementSpec statement =
        jdbc.sql(
                """
                SELECT m.transaction_id, m.line_number, m.direction, m.amount_minor, mk.currency_code,
                       coalesce(d.description, m.transaction_type) AS description, m.reference,
                       m.booked_at, (m.effective_at AT TIME ZONE mk.time_zone)::date AS value_date,
                       m.balance_after_minor,
                       EXISTS (SELECT 1 FROM movement r
                               WHERE r.account_id = m.account_id
                                 AND r.reverses_transaction_id = m.transaction_id) AS reversed
                FROM movement m
                JOIN account a ON a.id = m.account_id
                JOIN product p ON p.code = a.product_code
                JOIN market mk ON mk.code = p.market_code
                LEFT JOIN movement_description d ON d.transaction_type = m.transaction_type
                WHERE %s
                ORDER BY m.booked_at DESC, m.transaction_id DESC, m.line_number DESC
                LIMIT :limit
                """
                    .formatted(where))
            .param("account", accountId)
            .param("limit", limit);
    for (int i = 0; i < names.size(); i++) {
      statement = statement.param(names.get(i), values.get(i));
    }
    return statement
        .query((row, number) ->
            new MovementView(
                row.getObject("transaction_id", UUID.class),
                row.getInt("line_number"),
                row.getBoolean("reversed"),
                row.getString("direction"),
                row.getLong("amount_minor"),
                row.getString("currency_code"),
                row.getString("description"),
                row.getString("reference"),
                row.getObject("booked_at", OffsetDateTime.class).toInstant(),
                row.getObject("value_date", LocalDate.class),
                row.getLong("balance_after_minor")))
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
   * Where a movement stands in the newest-first order.
   *
   * @param bookedAt when it was recorded
   * @param transactionId its transaction
   * @param lineNumber its entry
   */
  record Position(Instant bookedAt, UUID transactionId, int lineNumber) {}
}
