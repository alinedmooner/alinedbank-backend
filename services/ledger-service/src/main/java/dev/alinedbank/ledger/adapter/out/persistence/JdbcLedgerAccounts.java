package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.LedgerAccounts;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.LedgerAccount;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Ledger accounts in the {@code ledger_account} table, with their class from their purpose. */
@Repository
class JdbcLedgerAccounts implements LedgerAccounts {

  /** Columns of an account, with its class through its purpose. */
  private static final String SELECT_ACCOUNT =
      """
      SELECT a.id, a.code, a.purpose_code, p.class_code, a.currency_code, a.owner_ref,
             a.overdraft_limit_minor, a.status
      FROM ledger_account a JOIN account_purpose p ON p.code = a.purpose_code
      """;

  /** Runs the queries. */
  private final JdbcClient jdbc;

  /**
   * Creates the adapter.
   *
   * @param jdbc runs the queries
   */
  JdbcLedgerAccounts(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<LedgerAccount> systemAccounts(Currency currency) {
    return jdbc.sql(
            SELECT_ACCOUNT + " WHERE a.owner_ref IS NULL AND a.currency_code = ? ORDER BY a.code")
        .param(currency.getCurrencyCode())
        .query((row, number) -> account(row))
        .list();
  }

  @Override
  public Set<Currency> operatingCurrencies() {
    return jdbc
        .sql("SELECT DISTINCT currency_code FROM ledger_account WHERE owner_ref IS NULL")
        .query(String.class)
        .list()
        .stream()
        .map(Currency::getInstance)
        .collect(Collectors.toUnmodifiableSet());
  }

  /**
   * Maps a row to an account.
   *
   * @param row the row
   * @return the account
   * @throws SQLException if a column cannot be read
   */
  private static LedgerAccount account(ResultSet row) throws SQLException {
    return new LedgerAccount(
        row.getObject("id", UUID.class),
        row.getString("code"),
        row.getString("purpose_code"),
        AccountClass.valueOf(row.getString("class_code")),
        Currency.getInstance(row.getString("currency_code")),
        row.getObject("owner_ref", UUID.class),
        row.getLong("overdraft_limit_minor"),
        AccountStatus.valueOf(row.getString("status")));
  }
}
