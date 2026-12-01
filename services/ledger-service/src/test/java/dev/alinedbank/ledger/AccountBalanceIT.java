package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_SUSPENSE;
import static dev.alinedbank.ledger.LedgerFixtures.creditBalance;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static dev.alinedbank.ledger.LedgerFixtures.drift;
import static dev.alinedbank.ledger.LedgerFixtures.number;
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
 * Stored balances in PostgreSQL. Every account has one, the database keeps it equal to the journal,
 * the service cannot write it, and at commit no customer's available balance is negative, whether a
 * posting or a lower overdraft limit would make it so. The bank's own accounts have no floor.
 */
@SpringBootTest
class AccountBalanceIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Test
  void openingAnAccountOpensItsBalance() throws SQLException {
    UUID ana = customer().id();

    assertThat(
            number(
                "SELECT count(*) FROM account_balance WHERE account_id = '"
                    + ana
                    + "' AND posted_debits_minor = 0 AND posted_credits_minor = 0 AND held_minor = 0"))
        .isEqualTo(1);
    assertThat(
            number(
                "SELECT count(*) FROM ledger_account a"
                    + " WHERE NOT EXISTS (SELECT 1 FROM account_balance b WHERE b.account_id = a.id)"))
        .isZero();
  }

  @Test
  void balancesFollowTheJournal() throws SQLException {
    UUID ana = customer().id();
    long nostroBefore = -creditBalance(EUR_NOSTRO);

    assertThat(transfer(EUR_NOSTRO, ana, 10_000)).isNull();

    assertThat(creditBalance(ana)).isEqualTo(10_000);
    assertThat(-creditBalance(EUR_NOSTRO)).isEqualTo(nostroBefore + 10_000);
    assertThat(drift()).isZero();
  }

  @Test
  void theServiceCannotWriteBalances() throws SQLException {
    UUID ana = customer().id();

    assertThat(
            failureOf(
                "UPDATE account_balance SET posted_credits_minor = 1 WHERE account_id = '"
                    + ana
                    + "'"))
        .isEqualTo("42501");
    assertThat(failureOf("DELETE FROM account_balance WHERE account_id = '" + ana + "'"))
        .isEqualTo("42501");
    assertThat(
            failureOf(
                "INSERT INTO account_balance (account_id) VALUES ('" + UUID.randomUUID() + "')"))
        .isEqualTo("42501");
  }

  @Test
  void noCustomerEndsATransactionBelowZeroPlusTheirOverdraft() throws SQLException {
    UUID ana = customer().id();
    assertThat(transfer(EUR_NOSTRO, ana, 100)).isNull();

    assertThat(transfer(ana, EUR_CLEARING, 150)).isEqualTo("23514");
    assertThat(creditBalance(ana)).isEqualTo(100);

    assertThat(
            failureOf(
                "UPDATE ledger_account SET overdraft_limit_minor = 100 WHERE id = '" + ana + "'"))
        .isNull();
    assertThat(transfer(ana, EUR_CLEARING, 150)).isNull();
    assertThat(creditBalance(ana)).isEqualTo(-50);

    assertThat(
            failureOf(
                "UPDATE ledger_account SET overdraft_limit_minor = 10 WHERE id = '" + ana + "'"))
        .isEqualTo("23514");
    assertThat(
            failureOf(
                "UPDATE ledger_account SET overdraft_limit_minor = 50 WHERE id = '" + ana + "'"))
        .isNull();
  }

  @Test
  void theBanksOwnAccountsHaveNoFloor() throws SQLException {
    long suspenseBefore = creditBalance(EUR_SUSPENSE);

    assertThat(transfer(EUR_SUSPENSE, EUR_NOSTRO, suspenseBefore + 1_000)).isNull();

    assertThat(creditBalance(EUR_SUSPENSE)).isEqualTo(-1_000);
    assertThat(drift()).isZero();
  }

  /**
   * Debits one account and credits another in one transaction; returns the SQLState it failed with.
   */
  private static @Nullable String transfer(UUID from, UUID to, long amount) throws SQLException {
    UUID id = UUID.randomUUID();
    return failureOf(
        "INSERT INTO journal_transaction (id, idempotency_key, type_code, effective_at) VALUES ('"
            + id
            + "', 'balance-test:"
            + id
            + "', 'ADJUSTMENT', now())",
        "INSERT INTO journal_entry (transaction_id, line_number, account_id, side, amount_minor)"
            + " VALUES ('"
            + id
            + "', 1, '"
            + from
            + "', 'D', "
            + amount
            + "), ('"
            + id
            + "', 2, '"
            + to
            + "', 'C', "
            + amount
            + ")");
  }

  private static @Nullable String failureOf(String... statements) throws SQLException {
    try (Connection app = LedgerDatabase.asApp()) {
      app.setAutoCommit(false);
      try (Statement sql = app.createStatement()) {
        for (String statement : statements) {
          sql.execute(statement);
        }
        app.commit();
        return null;
      } catch (SQLException failure) {
        app.rollback();
        return failure.getSQLState();
      }
    }
  }
}
