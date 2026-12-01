package dev.alinedbank.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.ledger.application.Journal;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.platform.money.Money;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The journal in PostgreSQL. The service records and reads transactions through the {@link Journal}
 * port. The database itself refuses, even from SQL that bypasses the domain, a transaction that
 * does not balance in every currency, entries added to a recorded transaction, a reversal that does
 * not mirror its original, and any change or deletion, by the service's role or by the owner.
 */
@SpringBootTest
class JournalIT {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");
  private static final Currency EUR = Currency.getInstance("EUR");
  private static final LedgerAccount NOSTRO =
      new LedgerAccount(
          UUID.fromString("00000000-0000-4000-8000-00000000e001"),
          "EUR.NOSTRO",
          "NOSTRO",
          AccountClass.ASSET,
          EUR,
          null,
          0,
          AccountStatus.OPEN);
  private static final UUID MXN_NOSTRO = UUID.fromString("00000000-0000-4000-8000-00000000d001");

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Autowired Journal journal;

  @Autowired PlatformTransactionManager transactionManager;

  @Test
  void recordsATransactionAndReadsItBackUnchanged() throws SQLException {
    LedgerAccount ana = customer();
    JournalTransaction deposit =
        JournalTransaction.draft(
                UUID.randomUUID(), "rail:sepa:" + UUID.randomUUID(), "DEPOSIT", NOW, "sepa-123")
            .debit(NOSTRO, Money.of(10_000, EUR))
            .credit(ana, Money.of(10_000, EUR))
            .post();

    inTransaction(() -> assertThat(journal.record(deposit)).isTrue());

    assertThat(journal.find(deposit.id())).contains(deposit);
    assertThat(journal.findByIdempotencyKey(deposit.idempotencyKey())).contains(deposit);
    assertThat(journal.find(UUID.randomUUID())).isEmpty();
    assertThat(journal.findByIdempotencyKey("unknown")).isEmpty();
  }

  @Test
  void recordsAReversalOnceAndAKeyOnlyForItsFirstTransaction() throws SQLException {
    JournalTransaction deposit = deposit(customer(), 500);
    inTransaction(() -> journal.record(deposit));
    JournalTransaction reversal =
        deposit.reverse(UUID.randomUUID(), deposit.idempotencyKey() + ":reverse", NOW);

    inTransaction(() -> journal.record(reversal));

    assertThat(journal.find(reversal.id())).contains(reversal);
    JournalTransaction secondReversal =
        deposit.reverse(UUID.randomUUID(), deposit.idempotencyKey() + ":again", NOW);
    assertThatThrownBy(() -> inTransaction(() -> journal.record(secondReversal)))
        .isInstanceOf(DuplicateKeyException.class);
    JournalTransaction sameKey =
        JournalTransaction.draft(UUID.randomUUID(), deposit.idempotencyKey(), "DEPOSIT", NOW, null)
            .debit(NOSTRO, Money.of(1, EUR))
            .credit(customer(), Money.of(1, EUR))
            .post();
    inTransaction(() -> assertThat(journal.record(sameKey)).isFalse());
    assertThat(journal.find(sameKey.id())).isEmpty();
  }

  @Test
  void refusesToRecordOutsideADatabaseTransaction() throws SQLException {
    JournalTransaction deposit = deposit(customer(), 100);

    assertThatThrownBy(() -> journal.record(deposit)).isInstanceOf(IllegalStateException.class);
    assertThat(journal.find(deposit.id())).isEmpty();
  }

  @Test
  void theDatabaseRefusesTransactionsThatDoNotBalance() throws SQLException {
    UUID ana = customer().id();
    UUID id = UUID.randomUUID();

    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, NOSTRO.id(), "D", 100),
                entry(id, 2, ana, "C", 99)))
        .isEqualTo("23514");
    assertThat(failureOf(transaction(id, "DEPOSIT", null))).isEqualTo("23514");
    assertThat(failureOf(transaction(id, "DEPOSIT", null), entry(id, 1, NOSTRO.id(), "D", 100)))
        .isEqualTo("23514");
    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, NOSTRO.id(), "D", 100),
                entry(id, 2, MXN_NOSTRO, "C", 100)))
        .isEqualTo("23514");
  }

  @Test
  void theDatabaseRefusesMalformedEntries() throws SQLException {
    UUID ana = customer().id();
    UUID id = UUID.randomUUID();

    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, NOSTRO.id(), "D", 0),
                entry(id, 2, ana, "C", 0)))
        .isEqualTo("23514");
    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, NOSTRO.id(), "X", 100),
                entry(id, 2, ana, "C", 100)))
        .isEqualTo("23514");
    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, UUID.randomUUID(), "D", 100),
                entry(id, 2, ana, "C", 100)))
        .isEqualTo("23503");
    assertThat(failureOf(transaction(id, "GIFT", null))).isEqualTo("23503");
    assertThat(
            failureOf(
                "INSERT INTO journal_transaction"
                    + " (id, idempotency_key, type_code, effective_at, recorded_at)"
                    + " VALUES ('"
                    + id
                    + "', 'k-"
                    + id
                    + "', 'DEPOSIT', now(), now() - interval '1 day')"))
        .isEqualTo("42501");
  }

  @Test
  void entriesCannotBeAddedToARecordedTransaction() throws SQLException {
    UUID ana = customer().id();
    UUID id = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, NOSTRO.id(), "D", 100),
                entry(id, 2, ana, "C", 100)))
        .isNull();

    assertThat(failureOf(entry(id, 3, NOSTRO.id(), "D", 5), entry(id, 4, ana, "C", 5)))
        .isEqualTo("23514");
  }

  @Test
  void theDatabaseOnlyAcceptsReversalsThatMirrorAnOriginal() throws SQLException {
    UUID ana = customer().id();
    UUID original = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(original, "DEPOSIT", null),
                entry(original, 1, NOSTRO.id(), "D", 100),
                entry(original, 2, ana, "C", 100)))
        .isNull();
    UUID reversal = UUID.randomUUID();

    assertThat(failureOf(transaction(reversal, "REVERSAL", null))).isEqualTo("23514");
    assertThat(failureOf(transaction(reversal, "DEPOSIT", original))).isEqualTo("23514");
    assertThat(
            failureOf(
                transaction(reversal, "REVERSAL", original),
                entry(reversal, 1, NOSTRO.id(), "D", 100),
                entry(reversal, 2, ana, "C", 100)))
        .isEqualTo("23514");
    assertThat(
            failureOf(
                transaction(reversal, "REVERSAL", original),
                entry(reversal, 1, NOSTRO.id(), "C", 60),
                entry(reversal, 2, ana, "D", 60)))
        .isEqualTo("23514");
    assertThat(
            failureOf(
                transaction(reversal, "REVERSAL", original),
                entry(reversal, 1, NOSTRO.id(), "C", 100),
                entry(reversal, 2, ana, "D", 100)))
        .isNull();
    UUID reversalOfReversal = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(reversalOfReversal, "REVERSAL", reversal),
                entry(reversalOfReversal, 1, NOSTRO.id(), "D", 100),
                entry(reversalOfReversal, 2, ana, "C", 100)))
        .isEqualTo("23514");
  }

  @Test
  void nobodyChangesOrDeletesTheJournal() throws SQLException {
    UUID ana = customer().id();
    UUID id = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(id, "DEPOSIT", null),
                entry(id, 1, NOSTRO.id(), "D", 100),
                entry(id, 2, ana, "C", 100)))
        .isNull();

    assertThat(
            failureOf(
                "UPDATE journal_entry SET amount_minor = 1 WHERE transaction_id = '" + id + "'"))
        .isEqualTo("42501");
    assertThat(failureOf("DELETE FROM journal_transaction WHERE id = '" + id + "'"))
        .isEqualTo("42501");
    assertThat(failureOf("TRUNCATE journal_entry")).isEqualTo("42501");

    try (Connection owner = LedgerDatabase.asOwner()) {
      assertThat(
              failureOf(
                  owner,
                  "UPDATE journal_entry SET amount_minor = 1 WHERE transaction_id = '" + id + "'"))
          .isEqualTo("23001");
      assertThat(failureOf(owner, "DELETE FROM journal_transaction WHERE id = '" + id + "'"))
          .isEqualTo("23001");
      assertThat(failureOf(owner, "TRUNCATE journal_entry")).isEqualTo("23001");
    }
  }

  private void inTransaction(Runnable action) {
    new TransactionTemplate(transactionManager).executeWithoutResult(status -> action.run());
  }

  private static JournalTransaction deposit(LedgerAccount account, long amountMinor) {
    return JournalTransaction.draft(
            UUID.randomUUID(), "test:" + UUID.randomUUID(), "DEPOSIT", NOW, null)
        .debit(NOSTRO, Money.of(amountMinor, EUR))
        .credit(account, Money.of(amountMinor, EUR))
        .post();
  }

  /** Opens a customer ledger account in EUR. */
  private static LedgerAccount customer() throws SQLException {
    UUID id = UUID.randomUUID();
    UUID owner = UUID.randomUUID();
    try (Connection app = LedgerDatabase.asApp();
        Statement sql = app.createStatement()) {
      sql.execute(
          "INSERT INTO ledger_account (id, code, purpose_code, currency_code, owner_ref) VALUES ('"
              + id
              + "', 'CUS."
              + id
              + "', 'CUSTOMER', 'EUR', '"
              + owner
              + "')");
    }
    return new LedgerAccount(
        id, "CUS." + id, "CUSTOMER", AccountClass.LIABILITY, EUR, owner, 0, AccountStatus.OPEN);
  }

  private static String transaction(UUID id, String type, @Nullable UUID reverses) {
    return "INSERT INTO journal_transaction"
        + " (id, idempotency_key, type_code, effective_at, reverses_transaction_id) VALUES ('"
        + id
        + "', 'sql:"
        + id
        + "', '"
        + type
        + "', now(), "
        + (reverses == null ? "NULL" : "'" + reverses + "'")
        + ")";
  }

  private static String entry(UUID transaction, int line, UUID account, String side, long amount) {
    return "INSERT INTO journal_entry (transaction_id, line_number, account_id, side, amount_minor)"
        + " VALUES ('"
        + transaction
        + "', "
        + line
        + ", '"
        + account
        + "', '"
        + side
        + "', "
        + amount
        + ")";
  }

  /**
   * Runs statements as the service's role in one transaction; returns the SQLState it failed with.
   */
  private static @Nullable String failureOf(String... statements) throws SQLException {
    try (Connection app = LedgerDatabase.asApp()) {
      return failureOf(app, statements);
    }
  }

  private static @Nullable String failureOf(Connection connection, String... statements)
      throws SQLException {
    connection.setAutoCommit(false);
    try (Statement sql = connection.createStatement()) {
      for (String statement : statements) {
        sql.execute(statement);
      }
      connection.commit();
      return null;
    } catch (SQLException failure) {
      connection.rollback();
      return failure.getSQLState();
    }
  }
}
