package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.AccountEntry;
import dev.alinedbank.ledger.application.EntryPosition;
import dev.alinedbank.ledger.application.Journal;
import dev.alinedbank.ledger.domain.Entry;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.Side;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The journal in the {@code journal_transaction} and {@code journal_entry} tables. An entry's
 * currency is read from its account, which is where the schema keeps it.
 */
@Repository
class JdbcJournal implements Journal {

  /** Columns of a transaction without its entries. */
  private static final String SELECT_TRANSACTION =
      """
      SELECT id, idempotency_key, type_code, effective_at, external_ref, reverses_transaction_id
      FROM journal_transaction
      """;

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the adapter.
   *
   * @param jdbc runs the statements
   */
  JdbcJournal(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean record(JournalTransaction transaction) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          "The journal records only inside a database transaction: its rules are checked at commit");
    }
    int inserted =
        jdbc.sql(
                """
                INSERT INTO journal_transaction
                  (id, idempotency_key, type_code, effective_at, external_ref, reverses_transaction_id)
                VALUES (:id, :key, :type, :effectiveAt, :externalRef, :reverses)
                ON CONFLICT (idempotency_key) DO NOTHING
                """)
            .param("id", transaction.id())
            .param("key", transaction.idempotencyKey())
            .param("type", transaction.type())
            .param(
                "effectiveAt", OffsetDateTime.ofInstant(transaction.effectiveAt(), ZoneOffset.UTC))
            .param("externalRef", transaction.externalRef(), Types.VARCHAR)
            .param("reverses", transaction.reversesTransactionId(), Types.OTHER)
            .update();
    if (inserted == 0) {
      return false;
    }
    for (Entry entry : transaction.entries()) {
      jdbc.sql(
              """
              INSERT INTO journal_entry (transaction_id, line_number, account_id, side, amount_minor)
              VALUES (:transaction, :line, :account, :side, :amount)
              """)
          .param("transaction", transaction.id())
          .param("line", entry.lineNumber())
          .param("account", entry.accountId())
          .param("side", entry.side().code())
          .param("amount", entry.amount().amountMinor())
          .update();
    }
    return true;
  }

  @Override
  public Optional<JournalTransaction> find(UUID id) {
    return load(SELECT_TRANSACTION + " WHERE id = ?", id);
  }

  @Override
  public Optional<JournalTransaction> findByIdempotencyKey(String idempotencyKey) {
    return load(SELECT_TRANSACTION + " WHERE idempotency_key = ?", idempotencyKey);
  }

  @Override
  public Optional<JournalTransaction> findReversalOf(UUID transactionId) {
    return load(SELECT_TRANSACTION + " WHERE reverses_transaction_id = ?", transactionId);
  }

  @Override
  public List<AccountEntry> entriesOf(UUID accountId, @Nullable EntryPosition after, int limit) {
    String query =
        """
        SELECT e.transaction_id, e.line_number, e.side, e.amount_minor, a.currency_code,
               t.type_code, t.effective_at, t.recorded_at, t.external_ref
        FROM journal_entry e
        JOIN journal_transaction t ON t.id = e.transaction_id
        JOIN ledger_account a ON a.id = e.account_id
        WHERE e.account_id = :account %s
        ORDER BY e.transaction_id DESC, e.line_number DESC
        LIMIT :limit
        """;
    JdbcClient.StatementSpec statement =
        after == null
            ? jdbc.sql(query.formatted(""))
            : jdbc.sql(
                    query.formatted(
                        "AND (e.transaction_id, e.line_number) < (:afterTransaction, :afterLine)"))
                .param("afterTransaction", after.transactionId())
                .param("afterLine", after.lineNumber());
    return statement
        .param("account", accountId)
        .param("limit", limit)
        .query((row, number) ->
            new AccountEntry(
                row.getObject("transaction_id", UUID.class),
                row.getInt("line_number"),
                row.getString("type_code"),
                row.getObject("effective_at", OffsetDateTime.class).toInstant(),
                row.getObject("recorded_at", OffsetDateTime.class).toInstant(),
                Side.fromCode(row.getString("side")),
                Money.of(
                    row.getLong("amount_minor"),
                    Currency.getInstance(row.getString("currency_code"))),
                row.getString("external_ref")))
        .list();
  }

  /**
   * Reads a transaction and its entries.
   *
   * @param query the transaction query, with one parameter
   * @param parameter its value
   * @return the transaction, or empty if the query finds none
   */
  private Optional<JournalTransaction> load(String query, Object parameter) {
    return jdbc.sql(query)
        .param(parameter)
        .query((row, number) -> header(row))
        .optional()
        .map(header -> header.with(entries(header.id())));
  }

  /**
   * Reads the entries of a transaction, in line order, with their accounts' currencies.
   *
   * @param transactionId the transaction
   * @return its entries
   */
  private List<Entry> entries(UUID transactionId) {
    return jdbc.sql(
            """
            SELECT e.line_number, e.account_id, e.side, e.amount_minor, a.currency_code
            FROM journal_entry e JOIN ledger_account a ON a.id = e.account_id
            WHERE e.transaction_id = ?
            ORDER BY e.line_number
            """)
        .param(transactionId)
        .query((row, number) ->
            new Entry(
                row.getInt("line_number"),
                row.getObject("account_id", UUID.class),
                Side.fromCode(row.getString("side")),
                Money.of(
                    row.getLong("amount_minor"),
                    Currency.getInstance(row.getString("currency_code")))))
        .list();
  }

  /**
   * Maps a transaction row.
   *
   * @param row the current row
   * @return the transaction's columns
   * @throws SQLException if a column cannot be read
   */
  private static Header header(ResultSet row) throws SQLException {
    return new Header(
        row.getObject("id", UUID.class),
        row.getString("idempotency_key"),
        row.getString("type_code"),
        row.getObject("effective_at", OffsetDateTime.class).toInstant(),
        row.getString("external_ref"),
        row.getObject("reverses_transaction_id", UUID.class));
  }

  /**
   * A transaction's own columns, read before its entries.
   *
   * @param id the identifier
   * @param idempotencyKey the idempotency key
   * @param type the type
   * @param effectiveAt when it takes effect
   * @param externalRef the external reference
   * @param reversesTransactionId the transaction it reverses
   */
  private record Header(
      UUID id,
      String idempotencyKey,
      String type,
      Instant effectiveAt,
      @Nullable String externalRef,
      @Nullable UUID reversesTransactionId) {

    /**
     * Completes the transaction with its entries, checking its invariants again.
     *
     * @param entries the entries
     * @return the transaction
     */
    JournalTransaction with(List<Entry> entries) {
      return new JournalTransaction(
          id, idempotencyKey, type, effectiveAt, externalRef, reversesTransactionId, entries);
    }
  }
}
