package dev.alinedbank.payment.domain;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.error.FieldViolation;
import dev.alinedbank.platform.money.AccountIdentifier;
import dev.alinedbank.platform.money.Clabe;
import dev.alinedbank.platform.money.Iban;
import dev.alinedbank.platform.money.InvalidAccountIdentifierException;
import java.util.List;

/** Reads account numbers as the front-end's {@code AccountIdentifier} gives them. */
public final class AccountIdentifiers {

  /** Not instantiable. */
  private AccountIdentifiers() {}

  /**
   * Parses an account number of a kind.
   *
   * @param kind {@code IBAN} or {@code CLABE}
   * @param value the number, with or without spaces
   * @param field the request field it came from, which the failure points at
   * @return the number in wire format
   * @throws DomainException {@code invalid_account_identifier} if it is not a valid number of that
   *     kind
   */
  public static AccountIdentifier parse(String kind, String value, String field) {
    try {
      return switch (kind) {
        case "IBAN" -> Iban.parse(value);
        case "CLABE" -> Clabe.parse(value);
        default -> throw invalid(kind, field);
      };
    } catch (InvalidAccountIdentifierException notValid) {
      DomainException invalid = invalid(kind, field);
      invalid.initCause(notValid);
      throw invalid;
    }
  }

  /**
   * The failure for a number that is not valid.
   *
   * @param kind the kind it should have been
   * @param field the request field it came from
   * @return the failure (422), pointing at the field
   */
  private static DomainException invalid(String kind, String field) {
    String hint = "CLABE".equals(kind) ? "Enter a valid 18-digit CLABE" : "Enter a valid IBAN";
    return new DomainException(
        ErrorCategory.UNPROCESSABLE,
        "invalid_account_identifier",
        "The account number is not valid",
        List.of(new FieldViolation(field, "invalid_account_identifier", hint)));
  }
}
