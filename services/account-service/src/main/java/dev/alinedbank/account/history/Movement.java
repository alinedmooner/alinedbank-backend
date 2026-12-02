package dev.alinedbank.account.history;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A ledger entry on a customer's account, as the ledger published it.
 *
 * @param accountId the account
 * @param transactionId the ledger transaction
 * @param lineNumber the entry's position in it
 * @param transactionType the ledger's transaction type
 * @param direction {@code CREDIT} (money in) or {@code DEBIT} (money out)
 * @param amountMinor the amount in minor units, positive
 * @param balanceAfterMinor the account's ledger balance after the transaction
 * @param reference the transaction's reference outside the ledger, if any
 * @param reversesTransactionId for a reversal, the transaction it cancels
 * @param bookedAt when the ledger recorded it
 * @param effectiveAt when it takes effect
 */
record Movement(
    UUID accountId,
    UUID transactionId,
    int lineNumber,
    String transactionType,
    String direction,
    long amountMinor,
    long balanceAfterMinor,
    @Nullable String reference,
    @Nullable UUID reversesTransactionId,
    Instant bookedAt,
    Instant effectiveAt) {}
