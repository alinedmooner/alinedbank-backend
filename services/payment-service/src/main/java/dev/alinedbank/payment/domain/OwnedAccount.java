package dev.alinedbank.payment.domain;

import java.util.Currency;
import java.util.UUID;

/**
 * An AlinedBank account with its owner, as account-service describes it: what a payment is paid
 * from.
 *
 * @param accountId the account (account-service's identifier)
 * @param customerId its owner
 * @param ledgerAccountId its ledger account, where funds are held
 * @param currency its currency
 * @param status its status
 */
public record OwnedAccount(
    UUID accountId, UUID customerId, UUID ledgerAccountId, Currency currency, String status) {}
