package dev.alinedbank.ledger.domain;

/** The side of a journal entry. Every transaction has equal totals on both sides. */
public enum Side {
  /** Left side: increases assets and expenses, decreases liabilities, equity and income. */
  DEBIT("D"),
  /** Right side: increases liabilities, equity and income, decreases assets and expenses. */
  CREDIT("C");

  /** One-letter code stored in the database. */
  private final String code;

  /**
   * Creates a side.
   *
   * @param code its one-letter code
   */
  Side(String code) {
    this.code = code;
  }

  /**
   * Returns the code stored in the database.
   *
   * @return {@code D} or {@code C}
   */
  public String code() {
    return code;
  }

  /**
   * Returns the other side.
   *
   * @return credit for debit, debit for credit
   */
  public Side opposite() {
    return this == DEBIT ? CREDIT : DEBIT;
  }

  /**
   * Reads a side from its code.
   *
   * @param code {@code D} or {@code C}
   * @return the side
   * @throws IllegalArgumentException for any other code
   */
  public static Side fromCode(String code) {
    for (Side side : values()) {
      if (side.code.equals(code)) {
        return side;
      }
    }
    throw new IllegalArgumentException("Not a side: " + code);
  }
}
