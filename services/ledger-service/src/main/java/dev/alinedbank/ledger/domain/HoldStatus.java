package dev.alinedbank.ledger.domain;

/** Where a hold stands. Only an active hold reserves money; the others are final. */
public enum HoldStatus {
  /** Reserving its amount; may still be captured, released or expire. */
  ACTIVE,
  /** Ended by a capture transaction that debited the account. */
  CAPTURED,
  /** Ended without moving money, at the request of the service that placed it. */
  RELEASED,
  /** Ended without moving money because it reached its expiry. */
  EXPIRED
}
