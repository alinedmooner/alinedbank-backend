package dev.alinedbank.platform.money;

/** Thrown when text is not a valid account identifier of the expected kind. */
public final class InvalidAccountIdentifierException extends IllegalArgumentException {

  /** Serialization version. */
  private static final long serialVersionUID = 1L;

  /** The kind of identifier that was expected. */
  private final AccountIdentifierKind kind;

  /**
   * Creates the exception.
   *
   * @param kind the kind of identifier that was expected
   * @param reason why the input was rejected; it never contains the full identifier
   */
  public InvalidAccountIdentifierException(AccountIdentifierKind kind, String reason) {
    super("Invalid " + kind + ": " + reason);
    this.kind = kind;
  }

  /**
   * Returns the kind of identifier that was expected.
   *
   * @return the kind, so callers can report which field was wrong
   */
  public AccountIdentifierKind kind() {
    return kind;
  }
}
