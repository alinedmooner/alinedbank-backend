package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.LedgerAccounts;
import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.LedgerAccount;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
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

  @Override
  public Optional<LedgerAccount> find(UUID id) {
    return jdbc.sql(SELECT_ACCOUNT + " WHERE a.id = ?")
        .param(id)
        .query((row, number) -> account(row))
        .optional();
  }

  @Override
  public Optional<LedgerAccount> findByOwner(UUID ownerRef) {
    return jdbc.sql(SELECT_ACCOUNT + " WHERE a.owner_ref = ?")
        .param(ownerRef)
        .query((row, number) -> account(row))
        .optional();
  }

  @Override
  public boolean open(LedgerAccount account) {
    return jdbc.sql(
                """
                INSERT INTO ledger_account
                  (id, code, purpose_code, currency_code, owner_ref, overdraft_limit_minor, status)
                VALUES (:id, :code, :purpose, :currency, :owner, :overdraft, :status)
                ON CONFLICT (owner_ref) WHERE owner_ref IS NOT NULL DO NOTHING
                """)
            .param("id", account.id())
            .param("code", account.code())
            .param("purpose", account.purpose())
            .param("currency", account.currency().getCurrencyCode())
            .param("owner", account.ownerRef())
            .param("overdraft", account.overdraftLimitMinor())
            .param("status", account.status().name())
            .update()
        == 1;
  }

  @Override
  public Optional<AccountBalance> balance(UUID id) {
    return jdbc.sql(
            """
            SELECT a.id, a.code, a.purpose_code, p.class_code, a.currency_code, a.owner_ref,
                   a.overdraft_limit_minor, a.status,
                   b.posted_debits_minor, b.posted_credits_minor, b.held_minor
            FROM ledger_account a
            JOIN account_purpose p ON p.code = a.purpose_code
            JOIN account_balance b ON b.account_id = a.id
            WHERE a.id = ?
            """)
        .param(id)
        .query((row, number) -> balance(row))
        .optional();
  }

  /**
   * Maps a row of an account joined with its balance.
   *
   * @param row the row
   * @return the account with its balance
   * @throws SQLException if a column cannot be read
   */
  static AccountBalance balance(ResultSet row) throws SQLException {
    return new AccountBalance(
        account(row),
        row.getLong("posted_debits_minor"),
        row.getLong("posted_credits_minor"),
        row.getLong("held_minor"));
  }

  /**
   * Maps a row to an account.
   *
   * @param row the row
   * @return the account
   * @throws SQLException if a column cannot be read
   */
  static LedgerAccount account(ResultSet row) throws SQLException {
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
