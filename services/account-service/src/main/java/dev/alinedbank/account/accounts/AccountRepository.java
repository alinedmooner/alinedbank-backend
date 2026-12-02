package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.money.AccountIdentifierKind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Accounts and products in the {@code account}, {@code product} and {@code market} tables. */
@Repository
class AccountRepository {

  /** Columns of a product with its market. */
  private static final String PRODUCT_COLUMNS =
      """
      p.code AS product_code, p.type_code, p.display_name, p.market_code, m.currency_code,
      m.identifier_kind
      """;

  /** Columns of an account with its product. */
  private static final String SELECT_ACCOUNT =
      "SELECT a.id, a.customer_ref, a.identifier, a.nickname, a.status, a.ledger_account_id,"
          + " a.opened_on, "
          + PRODUCT_COLUMNS
          + " FROM account a JOIN product p ON p.code = a.product_code"
          + " JOIN market m ON m.code = p.market_code";

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the repository.
   *
   * @param jdbc runs the statements
   */
  AccountRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Finds a product.
   *
   * @param code its code
   * @return the product with its market, or empty
   */
  Optional<Product> product(String code) {
    return jdbc.sql(
            "SELECT "
                + PRODUCT_COLUMNS
                + " FROM product p JOIN market m ON m.code = p.market_code WHERE p.code = ?")
        .param(code)
        .query((row, number) -> product(row))
        .optional();
  }

  /**
   * Takes the next account number; numbers are never reused, and a failed opening leaves a gap.
   *
   * @return the number
   */
  long nextAccountNumber() {
    return jdbc.sql("SELECT nextval('account_number')").query(Long.class).single();
  }

  /**
   * Stores a new account.
   *
   * @param account the account
   */
  void insert(Account account) {
    jdbc.sql(
            """
            INSERT INTO account
              (id, customer_ref, product_code, identifier, nickname, status, ledger_account_id,
               opened_on)
            VALUES (:id, :customer, :product, :identifier, :nickname, :status, :ledger, :openedOn)
            """)
        .param("id", account.id())
        .param("customer", account.customerRef())
        .param("product", account.product().code())
        .param("identifier", account.identifier())
        .param("nickname", account.nickname(), java.sql.Types.VARCHAR)
        .param("status", account.status())
        .param("ledger", account.ledgerAccountId())
        .param("openedOn", account.openedOn())
        .update();
  }

  /**
   * Finds an account.
   *
   * @param id its identifier
   * @return the account, or empty
   */
  Optional<Account> find(UUID id) {
    return jdbc.sql(SELECT_ACCOUNT + " WHERE a.id = ?")
        .param(id)
        .query((row, number) -> account(row))
        .optional();
  }

  /**
   * Finds an account by its number.
   *
   * @param identifier the IBAN or CLABE, in electronic format
   * @return the account, or empty
   */
  Optional<Account> findByIdentifier(String identifier) {
    return jdbc.sql(SELECT_ACCOUNT + " WHERE a.identifier = ?")
        .param(identifier)
        .query((row, number) -> account(row))
        .optional();
  }

  /**
   * Lists a customer's accounts, oldest first.
   *
   * @param customerRef the customer
   * @return the accounts
   */
  List<Account> ofCustomer(UUID customerRef) {
    return jdbc.sql(SELECT_ACCOUNT + " WHERE a.customer_ref = ? ORDER BY a.opened_at, a.id")
        .param(customerRef)
        .query((row, number) -> account(row))
        .list();
  }

  /**
   * Maps a product row.
   *
   * @param row the row
   * @return the product
   * @throws SQLException if a column cannot be read
   */
  private static Product product(ResultSet row) throws SQLException {
    return new Product(
        row.getString("product_code"),
        row.getString("type_code"),
        row.getString("display_name"),
        row.getString("market_code"),
        Currency.getInstance(row.getString("currency_code")),
        AccountIdentifierKind.valueOf(row.getString("identifier_kind")));
  }

  /**
   * Maps an account row.
   *
   * @param row the row
   * @return the account
   * @throws SQLException if a column cannot be read
   */
  private static Account account(ResultSet row) throws SQLException {
    return new Account(
        row.getObject("id", UUID.class),
        row.getObject("customer_ref", UUID.class),
        product(row),
        row.getString("identifier"),
        row.getString("nickname"),
        row.getString("status"),
        row.getObject("ledger_account_id", UUID.class),
        row.getObject("opened_on", java.time.LocalDate.class));
  }
}
