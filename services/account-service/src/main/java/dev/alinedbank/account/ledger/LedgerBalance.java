package dev.alinedbank.account.ledger;

import dev.alinedbank.platform.money.Money;

/**
 * An account's balances, as the ledger keeps them.
 *
 * @param ledger the sum of booked entries, positive when the bank owes the customer
 * @param available what the customer can spend now: ledger minus holds plus the overdraft limit
 * @param overdraftLimit how far below zero the available balance may go
 */
public record LedgerBalance(Money ledger, Money available, Money overdraftLimit) {}
