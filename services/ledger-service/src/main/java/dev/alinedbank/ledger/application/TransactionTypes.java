package dev.alinedbank.ledger.application;

/** The ledger's transaction types, which are reference data. */
@FunctionalInterface
public interface TransactionTypes {

  /**
   * Tells whether a transaction type exists.
   *
   * @param code the type's code, for example {@code DEPOSIT}
   * @return {@code true} if the ledger has it
   */
  boolean exists(String code);
}
