package dev.alinedbank.payment.application;

import dev.alinedbank.platform.money.Money;
import java.util.Currency;
import java.util.UUID;

/** Credits money that arrived from outside the bank (the ledger). */
@FunctionalInterface
public interface LedgerPostings {

  /**
   * Posts a deposit: the bank's nostro in the currency is debited, the account credited. The key
   * makes a retry record nothing new and return the same transaction.
   *
   * @param idempotencyKey a key derived from the rail message
   * @param currency the currency
   * @param creditTo the ledger account credited
   * @param amount the amount
   * @param externalRef the rail message's identifier
   * @return the ledger transaction
   * @throws dev.alinedbank.platform.error.DomainException {@code ledger_unavailable}
   */
  UUID deposit(
      String idempotencyKey, Currency currency, UUID creditTo, Money amount, String externalRef);
}
