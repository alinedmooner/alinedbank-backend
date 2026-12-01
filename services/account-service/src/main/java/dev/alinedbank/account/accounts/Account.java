package dev.alinedbank.account.accounts;

import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A customer's account.
 *
 * @param id its identifier, also the owner of its ledger account
 * @param customerRef the customer who holds it
 * @param product what it is
 * @param identifier its IBAN or CLABE, without spaces
 * @param nickname the name the customer gave it, if any
 * @param status {@code ACTIVE}, {@code BLOCKED} or {@code CLOSED}
 * @param ledgerAccountId the ledger account that holds its money
 * @param openedOn the day it was opened
 */
public record Account(
    UUID id,
    UUID customerRef,
    Product product,
    String identifier,
    @Nullable String nickname,
    String status,
    UUID ledgerAccountId,
    LocalDate openedOn) {

  /**
   * Returns the name customers see.
   *
   * @return the nickname, or the product's name when there is none
   */
  public String displayName() {
    return nickname == null ? product.displayName() : nickname;
  }
}
