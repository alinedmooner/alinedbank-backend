package dev.alinedbank.payment.application;

import dev.alinedbank.payment.domain.OwnedAccount;
import java.util.Optional;
import java.util.UUID;

/** account-service's accounts with their owners: what a customer may pay from. */
@FunctionalInterface
public interface AccountOwners {

  /**
   * Finds an account and its owner by account-service's identifier.
   *
   * @param accountId the account
   * @return the account, or empty if there is none
   * @throws dev.alinedbank.platform.error.DomainException {@code accounts_unavailable}
   */
  Optional<OwnedAccount> findById(UUID accountId);
}
