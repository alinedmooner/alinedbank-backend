package dev.alinedbank.account.history;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Which movements to list; every criterion is optional.
 *
 * @param from the earliest booking date, inclusive, in the account's time zone
 * @param to the latest booking date, inclusive, in the account's time zone
 * @param direction only {@code CREDIT} or {@code DEBIT}
 * @param text case-insensitive text found in the description or the reference
 */
record MovementFilter(
    @Nullable LocalDate from,
    @Nullable LocalDate to,
    @Nullable Direction direction,
    @Nullable String text) {}
