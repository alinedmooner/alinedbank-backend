package dev.alinedbank.ledger.adapter.out.persistence;

import dev.alinedbank.ledger.application.TransactionTypes;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Transaction types in the {@code transaction_type} table. */
@Repository
class JdbcTransactionTypes implements TransactionTypes {

  /** Runs the query. */
  private final JdbcClient jdbc;

  /**
   * Creates the adapter.
   *
   * @param jdbc runs the query
   */
  JdbcTransactionTypes(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean exists(String code) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM transaction_type WHERE code = ?)")
        .param(code)
        .query(Boolean.class)
        .single();
  }
}
