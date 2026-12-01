package dev.alinedbank.ledger;

import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.LedgerAccount;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Currency;
import java.util.UUID;

/** Accounts and balances of the ledger's database, for integration tests. */
final class LedgerFixtures {

  static final Currency EUR = Currency.getInstance("EUR");
  static final UUID EUR_NOSTRO = UUID.fromString("00000000-0000-4000-8000-00000000e001");
  static final UUID EUR_CLEARING = UUID.fromString("00000000-0000-4000-8000-00000000e002");
  static final UUID EUR_SUSPENSE = UUID.fromString("00000000-0000-4000-8000-00000000e003");

  private LedgerFixtures() {}

  /** Opens a customer ledger account in EUR. */
  static LedgerAccount customer() throws SQLException {
    UUID id = UUID.randomUUID();
    UUID owner = UUID.randomUUID();
    execute(
        "INSERT INTO ledger_account (id, code, purpose_code, currency_code, owner_ref) VALUES ('"
            + id
            + "', 'CUS."
            + id
            + "', 'CUSTOMER', 'EUR', '"
            + owner
            + "')");
    return new LedgerAccount(
        id, "CUS." + id, "CUSTOMER", AccountClass.LIABILITY, EUR, owner, 0, AccountStatus.OPEN);
  }

  /** Runs a statement as the service's role. */
  static void execute(String sql) throws SQLException {
    try (Connection app = LedgerDatabase.asApp();
        Statement statement = app.createStatement()) {
      statement.execute(sql);
    }
  }

  /** Reads one number as the service's role. */
  static long number(String query) throws SQLException {
    try (Connection app = LedgerDatabase.asApp();
        Statement statement = app.createStatement();
        ResultSet rows = statement.executeQuery(query)) {
      rows.next();
      return rows.getLong(1);
    }
  }

  /** Credits minus debits of an account, as stored in account_balance. */
  static long creditBalance(UUID account) throws SQLException {
    return number(
        "SELECT posted_credits_minor - posted_debits_minor FROM account_balance WHERE account_id = '"
            + account
            + "'");
  }

  /** The amount held on an account, as stored in account_balance. */
  static long held(UUID account) throws SQLException {
    return number("SELECT held_minor FROM account_balance WHERE account_id = '" + account + "'");
  }

  /** Number of accounts whose stored balance disagrees with the journal or the holds. */
  static long drift() throws SQLException {
    return number("SELECT count(*) FROM account_balance_drift");
  }
}
