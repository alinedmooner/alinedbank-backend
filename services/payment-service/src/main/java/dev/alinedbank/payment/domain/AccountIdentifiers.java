package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.AccountIdentifier;
import dev.alinedbank.platform.money.Clabe;
import dev.alinedbank.platform.money.Iban;
import dev.alinedbank.platform.money.InvalidAccountIdentifierException;

/** Reads account numbers as the front-end's {@code AccountIdentifier} gives them. */
public final class AccountIdentifiers {

  /** Not instantiable. */
  private AccountIdentifiers() {}

  /**
   * Parses an account number of a kind.
   *
   * @param kind {@code IBAN} or {@code CLABE}
   * @param value the number, with or without spaces
   * @return the number in wire format
   * @throws DomainException {@code invalid_account_identifier} if it is not a valid number of that
   *     kind
   */
  public static AccountIdentifier parse(String kind, String value) {
    try {
      return switch (kind) {
        case "IBAN" -> Iban.parse(value);
        case "CLABE" -> Clabe.parse(value);
        default -> throw invalid();
      };
    } catch (InvalidAccountIdentifierException notValid) {
      DomainException invalid = invalid();
      invalid.initCause(notValid);
      throw invalid;
    }
  }

  /**
   * The failure for a number that is not valid.
   *
   * @return the failure (422)
   */
  private static DomainException invalid() {
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "invalid_account_identifier",
        "The account number is not valid");
  }
}
