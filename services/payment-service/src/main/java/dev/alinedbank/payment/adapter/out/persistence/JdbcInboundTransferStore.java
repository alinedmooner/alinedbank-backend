package dev.alinedbank.payment.adapter.out.persistence;

import dev.alinedbank.payment.application.InboundTransferStore;
import dev.alinedbank.payment.domain.InboundTransfer;
import dev.alinedbank.payment.domain.Receipt;
import dev.alinedbank.payment.domain.Scheme;
import dev.alinedbank.platform.money.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Receipts in the {@code inbound_transfer} table, one per scheme and message. */
@Repository
class JdbcInboundTransferStore implements InboundTransferStore {

  /** Runs the statements. */
  private final JdbcClient jdbc;

  /**
   * Creates the store.
   *
   * @param jdbc runs the statements
   */
  JdbcInboundTransferStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<Receipt> find(Scheme scheme, String messageId) {
    return jdbc.sql("SELECT * FROM inbound_transfer WHERE scheme = ? AND message_id = ?")
        .param(scheme.name())
        .param(messageId)
        .query((row, number) -> receipt(row))
        .optional();
  }

  @Override
  public boolean save(Receipt receipt) {
    InboundTransfer transfer = receipt.transfer();
    return jdbc.sql(
                """
                INSERT INTO inbound_transfer
                  (scheme, message_id, creditor_identifier, amount_minor, currency_code, debtor_name,
                   debtor_identifier, remittance_information, received_at, status, reason_code,
                   account_ref, ledger_transaction_id)
                VALUES (:scheme, :message, :creditor, :amount, :currency, :debtorName, :debtor,
                        :remittance, :receivedAt, :status, :reason, :account, :transaction)
                ON CONFLICT (scheme, message_id) DO NOTHING
                """)
            .param("scheme", transfer.scheme().name())
            .param("message", transfer.messageId())
            .param("creditor", transfer.creditorIdentifier())
            .param("amount", transfer.amount().amountMinor())
            .param("currency", transfer.amount().currency().getCurrencyCode())
            .param("debtorName", transfer.debtorName())
            .param("debtor", transfer.debtorIdentifier(), Types.VARCHAR)
            .param("remittance", transfer.remittanceInformation(), Types.VARCHAR)
            .param("receivedAt", OffsetDateTime.ofInstant(receipt.receivedAt(), ZoneOffset.UTC))
            .param("status", receipt.accepted() ? "ACCEPTED" : "REJECTED")
            .param("reason", receipt.reasonCode(), Types.VARCHAR)
            .param("account", receipt.accountId(), Types.OTHER)
            .param("transaction", receipt.ledgerTransactionId(), Types.OTHER)
            .update()
        == 1;
  }

  /**
   * Maps a row.
   *
   * @param row the row
   * @return the receipt
   * @throws SQLException if a column cannot be read
   */
  private static Receipt receipt(ResultSet row) throws SQLException {
    return new Receipt(
        new InboundTransfer(
            row.getString("message_id"),
            Scheme.valueOf(row.getString("scheme")),
            row.getString("creditor_identifier"),
            Money.of(
                row.getLong("amount_minor"), Currency.getInstance(row.getString("currency_code"))),
            row.getString("debtor_name"),
            row.getString("debtor_identifier"),
            row.getString("remittance_information")),
        row.getObject("received_at", OffsetDateTime.class).toInstant(),
        "ACCEPTED".equals(row.getString("status")),
        row.getString("reason_code"),
        row.getObject("account_ref", UUID.class),
        row.getObject("ledger_transaction_id", UUID.class));
  }
}
