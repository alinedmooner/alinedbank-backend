package dev.alinedbank.ledger.domain;

/**
 * The five classes of accounts of double-entry bookkeeping. A customer's money is a liability of
 * the bank (the bank owes it); the bank's money at a central or correspondent bank is an asset.
 */
public enum AccountClass {
  /** What the bank owns or is owed: nostro accounts, funds in transit. */
  ASSET(Side.DEBIT),
  /** What the bank owes: customer accounts, unidentified receipts. */
  LIABILITY(Side.CREDIT),
  /** The owners' stake: capital. */
  EQUITY(Side.CREDIT),
  /** What the bank earns: fees, interest charged. */
  INCOME(Side.CREDIT),
  /** What the bank spends: interest paid. */
  EXPENSE(Side.DEBIT);

  /** The side that increases accounts of this class. */
  private final Side normalSide;

  /**
   * Creates a class.
   *
   * @param normalSide the side that increases its accounts
   */
  AccountClass(Side normalSide) {
    this.normalSide = normalSide;
  }

  /**
   * Returns the side that increases accounts of this class.
   *
   * @return debit for assets and expenses, credit for the rest
   */
  public Side normalSide() {
    return normalSide;
  }

  /**
   * Tells whether an entry on a side increases the balance of accounts of this class.
   *
   * @param side the entry's side
   * @return {@code true} on the normal side
   */
  public boolean increasesWith(Side side) {
    return side == normalSide;
  }
}
