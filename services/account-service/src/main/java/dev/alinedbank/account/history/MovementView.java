package dev.alinedbank.account.history;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A movement as the customer reads it.
 *
 * @param transactionId the ledger transaction
 * @param lineNumber the entry's position in it
 * @param reversed whether a reversal cancelled it
 * @param direction {@code CREDIT} or {@code DEBIT}
 * @param amountMinor the amount in minor units
 * @param currency the account's currency
 * @param description what it is, from its transaction type
 * @param reference its reference outside the ledger, if any
 * @param bookedAt when the ledger recorded it
 * @param valueDate the date it takes effect, in the account's time zone
 * @param balanceAfterMinor the ledger balance after it
 */
record MovementView(
    UUID transactionId,
    int lineNumber,
    boolean reversed,
    String direction,
    long amountMinor,
    String currency,
    String description,
    @Nullable String reference,
    Instant bookedAt,
    LocalDate valueDate,
    long balanceAfterMinor) {}
