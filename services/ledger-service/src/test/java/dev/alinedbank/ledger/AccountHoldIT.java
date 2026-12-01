package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static dev.alinedbank.ledger.LedgerFixtures.drift;
import static dev.alinedbank.ledger.LedgerFixtures.held;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Holds in PostgreSQL, checked with SQL that bypasses the service. The database keeps
 * account_balance.held_minor equal to the active holds, and refuses at commit a hold the customer
 * cannot afford. A hold is resolved once, a capture must be a HOLD_CAPTURE transaction debiting the
 * hold's account by at most its amount, and nobody changes or deletes holds.
 */
@SpringBootTest
class AccountHoldIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Test
  void heldAmountsFollowPlacementsAndResolutions() throws SQLException {
    UUID ana = funded(1_000);
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();

    assertThat(failureOf(hold(first, ana, 600))).isNull();
    assertThat(failureOf(hold(second, ana, 300))).isNull();
    assertThat(held(ana)).isEqualTo(900);

    assertThat(failureOf(resolution(first, "RELEASED", null))).isNull();
    assertThat(held(ana)).isEqualTo(300);
    assertThat(failureOf(resolution(second, "EXPIRED", null))).isNull();
    assertThat(held(ana)).isZero();
    assertThat(drift()).isZero();
  }

  @Test
  void aHoldTheCustomerCannotAffordIsRefusedAtCommit() throws SQLException {
    UUID ana = funded(1_000);

    assertThat(failureOf(hold(UUID.randomUUID(), ana, 1_001))).isEqualTo("23514");
    assertThat(failureOf(hold(UUID.randomUUID(), ana, 0))).isEqualTo("23514");
    assertThat(held(ana)).isZero();
  }

  @Test
  void aHoldIsResolvedOnce() throws SQLException {
    UUID ana = funded(1_000);
    UUID hold = UUID.randomUUID();
    assertThat(failureOf(hold(hold, ana, 100))).isNull();

    assertThat(failureOf(resolution(hold, "RELEASED", null))).isNull();

    assertThat(failureOf(resolution(hold, "EXPIRED", null))).isEqualTo("23505");
    assertThat(failureOf(resolution(hold, "CAPTURED", null))).isEqualTo("23514");
    assertThat(failureOf(resolution(UUID.randomUUID(), "RELEASED", null))).isEqualTo("23503");
  }

  @Test
  void aCaptureMustDebitTheHoldsAccountByAtMostItsAmount() throws SQLException {
    UUID ana = funded(1_000);
    UUID hold = UUID.randomUUID();
    assertThat(failureOf(hold(hold, ana, 400))).isNull();

    UUID tooMuch = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(tooMuch, "HOLD_CAPTURE", ana, EUR_CLEARING, 401),
                resolution(hold, "CAPTURED", tooMuch)))
        .isEqualTo("23514");
    UUID wrongType = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(wrongType, "INTERNAL_TRANSFER", ana, EUR_CLEARING, 300),
                resolution(hold, "CAPTURED", wrongType)))
        .isEqualTo("23514");
    UUID otherAccount = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(otherAccount, "HOLD_CAPTURE", EUR_NOSTRO, EUR_CLEARING, 300),
                resolution(hold, "CAPTURED", otherAccount)))
        .isEqualTo("23514");

    UUID capture = UUID.randomUUID();
    assertThat(
            failureOf(
                transaction(capture, "HOLD_CAPTURE", ana, EUR_CLEARING, 350),
                resolution(hold, "CAPTURED", capture)))
        .isNull();
    assertThat(held(ana)).isZero();
    assertThat(LedgerFixtures.creditBalance(ana)).isEqualTo(650);
    assertThat(drift()).isZero();
  }

  @Test
  void nobodyChangesOrDeletesHolds() throws SQLException {
    UUID ana = funded(1_000);
    UUID hold = UUID.randomUUID();
    assertThat(failureOf(hold(hold, ana, 100))).isNull();
    assertThat(failureOf(resolution(hold, "RELEASED", null))).isNull();

    assertThat(failureOf("UPDATE account_hold SET amount_minor = 1 WHERE id = '" + hold + "'"))
        .isEqualTo("42501");
    assertThat(failureOf("DELETE FROM account_hold_resolution WHERE hold_id = '" + hold + "'"))
        .isEqualTo("42501");
    try (Connection owner = LedgerDatabase.asOwner()) {
      assertThat(
              failureOf(
                  owner, "UPDATE account_hold SET amount_minor = 1 WHERE id = '" + hold + "'"))
          .isEqualTo("23001");
      assertThat(
              failureOf(
                  owner, "DELETE FROM account_hold_resolution WHERE hold_id = '" + hold + "'"))
          .isEqualTo("23001");
    }
  }

  /** Opens a customer account and deposits into it. */
  private static UUID funded(long amount) throws SQLException {
    UUID account = customer().id();
    assertThat(failureOf(transaction(UUID.randomUUID(), "DEPOSIT", EUR_NOSTRO, account, amount)))
        .isNull();
    return account;
  }

  private static String hold(UUID id, UUID account, long amount) {
    return "INSERT INTO account_hold"
        + " (id, idempotency_key, account_id, amount_minor, placed_at, expires_at) VALUES ('"
        + id
        + "', 'hold:"
        + id
        + "', '"
        + account
        + "', "
        + amount
        + ", now(), now() + interval '7 days')";
  }

  private static String resolution(UUID hold, String outcome, @Nullable UUID capture) {
    return "INSERT INTO account_hold_resolution (hold_id, outcome, capture_transaction_id) VALUES ('"
        + hold
        + "', '"
        + outcome
        + "', "
        + (capture == null ? "NULL" : "'" + capture + "'")
        + ")";
  }

  private static String transaction(UUID id, String type, UUID debit, UUID credit, long amount) {
    return "INSERT INTO journal_transaction (id, idempotency_key, type_code, effective_at) VALUES ('"
        + id
        + "', 'hold-test:"
        + id
        + "', '"
        + type
        + "', now()); INSERT INTO journal_entry"
        + " (transaction_id, line_number, account_id, side, amount_minor) VALUES ('"
        + id
        + "', 1, '"
        + debit
        + "', 'D', "
        + amount
        + "), ('"
        + id
        + "', 2, '"
        + credit
        + "', 'C', "
        + amount
        + ")";
  }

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
