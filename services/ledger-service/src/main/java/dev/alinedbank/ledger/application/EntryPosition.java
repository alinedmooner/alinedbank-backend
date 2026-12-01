package dev.alinedbank.ledger.application;

import java.util.UUID;

/**
 * Where an entry stands in an account's history, which is ordered by transaction identifier (time
 * ordered) and line number, newest first.
 *
 * @param transactionId the entry's transaction
 * @param lineNumber the entry's position in it
 */
public record EntryPosition(UUID transactionId, int lineNumber) {}
