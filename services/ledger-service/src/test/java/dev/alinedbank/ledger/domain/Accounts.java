package dev.alinedbank.ledger.domain;

import java.util.Currency;
import java.util.UUID;

/** Ledger accounts for domain tests. */
final class Accounts {

  static final Currency EUR = Currency.getInstance("EUR");
  static final Currency MXN = Currency.getInstance("MXN");

  private Accounts() {}

  static LedgerAccount customer(Currency currency, long overdraftLimitMinor) {
    UUID id = UUID.randomUUID();
    return new LedgerAccount(
        id,
        "CUS." + id,
        "CUSTOMER",
        AccountClass.LIABILITY,
        currency,
        UUID.randomUUID(),
        overdraftLimitMinor,
        AccountStatus.OPEN);
  }

  static LedgerAccount customer(Currency currency) {
    return customer(currency, 0);
  }

  static LedgerAccount system(Currency currency, String purpose, AccountClass accountClass) {
    return new LedgerAccount(
        UUID.randomUUID(),
        currency.getCurrencyCode() + "." + purpose,
        purpose,
        accountClass,
        currency,
        null,
        0,
        AccountStatus.OPEN);
  }

  static LedgerAccount nostro(Currency currency) {
    return system(currency, "NOSTRO", AccountClass.ASSET);
  }

  static LedgerAccount fees(Currency currency) {
    return system(currency, "FEE_INCOME", AccountClass.INCOME);
  }

  static LedgerAccount blocked(LedgerAccount account) {
    return new LedgerAccount(
        account.id(),
        account.code(),
        account.purpose(),
        account.accountClass(),
        account.currency(),
        account.ownerRef(),
        account.overdraftLimitMinor(),
        AccountStatus.BLOCKED);
  }
}
