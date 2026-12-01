package dev.alinedbank.ledger.domain;

/** Whether a ledger account accepts postings. */
public enum AccountStatus {
  /** Accepts postings. */
  OPEN,
  /** Temporarily refuses postings, for example under an administrative block. */
  BLOCKED,
  /** Permanently closed; its history remains. */
  CLOSED
}
