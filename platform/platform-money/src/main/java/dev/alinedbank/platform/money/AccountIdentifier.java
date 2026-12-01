package dev.alinedbank.platform.money;

/**
 * An account number in one of the formats the bank supports. Instances are always valid: they can
 * only be created through the parsing and building methods of each implementation, which check the
 * check digits.
 */
public sealed interface AccountIdentifier permits Iban, Clabe {

  /** Text shown before the last four characters of a masked identifier. */
  String MASK = "•••• ";

  /**
   * Returns the kind of identifier.
   *
   * @return the kind, which tells the API and the front-end how to display and validate it
   */
  AccountIdentifierKind kind();

  /**
   * Returns the identifier in its wire format: upper case, no spaces.
   *
   * @return the electronic form, for example {@code ES9121000418450200051332}
   */
  String value();

  /**
   * Returns the identifier grouped for reading.
   *
   * @return the printed form, for example {@code ES91 2100 0418 4502 0005 1332}
   */
  String formatted();

  /**
   * Returns the identifier with everything but the last four characters hidden, for lists, logs and
   * notifications.
   *
   * @return for example {@code •••• 1332}
   */
  default String masked() {
    String value = value();
    return MASK + value.substring(value.length() - 4);
  }
}
