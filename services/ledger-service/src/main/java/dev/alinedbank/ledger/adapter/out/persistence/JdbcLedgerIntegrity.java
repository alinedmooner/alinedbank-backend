package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.LedgerIntegrity;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads the ledger's soundness from {@code account_balance}, which has one row per account, and
 * from the view {@code account_balance_drift}, which compares it with the whole journal and every
 * hold, so it is the expensive part.
 */
@Repository
class JdbcLedgerIntegrity implements LedgerIntegrity {

  /** Runs the queries. */
  private final JdbcClient jdbc;

  /**
   * Creates the adapter.
   *
   * @param jdbc runs the queries
   */
  JdbcLedgerIntegrity(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Map<Currency, Long> imbalanceByCurrency() {
    Map<Currency, Long> imbalance = new HashMap<>();
    jdbc.sql(
            """
            SELECT a.currency_code,
                   sum(b.posted_debits_minor) - sum(b.posted_credits_minor) AS imbalance_minor
            FROM account_balance b JOIN ledger_account a ON a.id = b.account_id
            GROUP BY a.currency_code
            """)
        .query(row -> {
          imbalance.put(
              Currency.getInstance(row.getString("currency_code")), row.getLong("imbalance_minor"));
        });
    return imbalance;
  }

  @Override
  public List<UUID> driftingAccounts(int limit) {
    return jdbc.sql("SELECT account_id FROM account_balance_drift ORDER BY account_id LIMIT ?")
        .param(limit)
        .query((row, number) -> row.getObject("account_id", UUID.class))
        .list();
  }
}
