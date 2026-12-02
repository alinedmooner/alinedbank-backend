package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.CreditedAccount;
import java.util.Optional;

/** Finds the bank's accounts by number (account-service). */
@FunctionalInterface
public interface AccountDirectory {

  /**
   * Finds an account.
   *
   * @param identifier its IBAN or CLABE
   * @return the account, or empty if no account has that number
   * @throws dev.alinedbank.platform.error.DomainException {@code accounts_unavailable}
   */
  Optional<CreditedAccount> findByNumber(String identifier);
}
