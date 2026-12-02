package dev.alinedbank.payment.domain;

import java.util.Currency;
import java.util.UUID;

/**
 * The account an incoming transfer names, as account-service describes it.
 *
 * @param accountId the account
 * @param ledgerAccountId the ledger account that holds its money
 * @param currency its currency
 * @param status {@code ACTIVE}, {@code BLOCKED} or {@code CLOSED}
 */
public record CreditedAccount(
    UUID accountId, UUID ledgerAccountId, Currency currency, String status) {}
