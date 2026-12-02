package dev.alinedbank.customer.accounts;

import java.util.UUID;

/** Opens a customer's first account (account-service). */
@FunctionalInterface
public interface AccountOpener {

  /**
   * Opens the account, once: repeating the call for the same customer and product opens nothing
   * more.
   *
   * @param customer the customer
   * @param productCode the product, for example {@code ES_CURRENT}
   * @throws dev.alinedbank.platform.error.DomainException {@code accounts_unavailable}
   */
  void openFirstAccount(UUID customer, String productCode);
}
