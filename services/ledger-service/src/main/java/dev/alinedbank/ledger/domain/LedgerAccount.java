package dev.alinedbank.ledger.domain;

import java.util.Currency;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An account of the ledger. Its class follows from its purpose, and its currency never changes, so
 * every amount posted to it is in that currency.
 *
 * @param id the account's identifier
 * @param code a stable, readable code, for example {@code EUR.NOSTRO}
 * @param purpose what the account is for, for example {@code CUSTOMER} or {@code FEE_INCOME}
 * @param accountClass its class, which follows from the purpose
 * @param currency the currency of every amount posted to it
 * @param ownerRef the account-service account it backs; {@code null} for system accounts
 * @param overdraftLimitMinor how far below zero its available balance may go, in minor units
 * @param status whether it accepts postings
 */
public record LedgerAccount(
    UUID id,
    String code,
    String purpose,
    AccountClass accountClass,
    Currency currency,
    @Nullable UUID ownerRef,
    long overdraftLimitMinor,
    AccountStatus status) {

  /**
   * Tells whether the account belongs to the bank rather than backing a customer's account.
   *
   * @return {@code true} for system accounts
   */
  public boolean isSystemAccount() {
    return ownerRef == null;
  }
}
