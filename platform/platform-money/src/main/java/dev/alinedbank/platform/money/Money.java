package dev.alinedbank.platform.money;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;

/**
 * An amount of money: a whole number of minor units of one ISO 4217 currency.
 *
 * <p>Cents for EUR and MXN, yen for JPY, fils (three digits) for KWD. A {@code long} holds ±92
 * quadrillion minor units, far beyond any balance, and keeps arithmetic exact: there is no {@code
 * double} anywhere and no rounding except in {@link #times(BigDecimal)}, which rounds half to even.
 * Operations that would overflow throw {@link ArithmeticException} instead of wrapping around, and
 * operations between currencies throw {@link CurrencyMismatchException}.
 *
 * @param amountMinor the amount in minor units; negative for debts and debits
 * @param currency the currency; it must have minor units (precious metals and funds do not)
 */
public record Money(long amountMinor, Currency currency) {

  /**
   * Checks that the currency has a defined number of minor digits.
   *
   * @param amountMinor the amount in minor units
   * @param currency the currency
   */
  public Money {
    if (currency.getDefaultFractionDigits() < 0) {
      throw new IllegalArgumentException(
          "Currency " + currency.getCurrencyCode() + " has no minor units");
    }
  }

  /**
   * Creates an amount.
   *
   * @param amountMinor the amount in minor units
   * @param currency the currency
   * @return the amount
   */
  public static Money of(long amountMinor, Currency currency) {
    return new Money(amountMinor, currency);
  }

  /**
   * Creates an amount from an ISO 4217 alphabetic code, as received from the API.
   *
   * @param amountMinor the amount in minor units
   * @param currencyCode the three-letter currency code, for example {@code EUR}
   * @return the amount
   * @throws IllegalArgumentException if the code is not an ISO 4217 currency with minor units
   */
  public static Money of(long amountMinor, String currencyCode) {
    return new Money(amountMinor, Currency.getInstance(currencyCode));
  }

  /**
   * Returns zero in a currency.
   *
   * @param currency the currency
   * @return zero minor units of {@code currency}
   */
  public static Money zero(Currency currency) {
    return new Money(0, currency);
  }

  /**
   * Converts a decimal amount in major units, such as {@code 1250.50}, without rounding.
   *
   * @param amount the amount in major units
   * @param currency the currency, which decides how many decimals are allowed
   * @return the amount in minor units
   * @throws ArithmeticException if {@code amount} has more decimals than the currency allows, or
   *     does not fit in a {@code long}
   */
  public static Money ofDecimal(BigDecimal amount, Currency currency) {
    int digits = minorDigits(currency);
    long minor = amount.setScale(digits, RoundingMode.UNNECESSARY).unscaledValue().longValueExact();
    return new Money(minor, currency);
  }

  /**
   * Adds an amount in the same currency.
   *
   * @param other the amount to add
   * @return the sum
   * @throws CurrencyMismatchException if the currencies differ
   * @throws ArithmeticException if the sum overflows
   */
  public Money plus(Money other) {
    requireSameCurrency(other);
    return new Money(Math.addExact(amountMinor, other.amountMinor), currency);
  }

  /**
   * Subtracts an amount in the same currency.
   *
   * @param other the amount to subtract
   * @return the difference
   * @throws CurrencyMismatchException if the currencies differ
   * @throws ArithmeticException if the difference overflows
   */
  public Money minus(Money other) {
    requireSameCurrency(other);
    return new Money(Math.subtractExact(amountMinor, other.amountMinor), currency);
  }

  /**
   * Returns the opposite amount.
   *
   * @return this amount with the sign reversed
   * @throws ArithmeticException for the most negative {@code long}, which has no opposite
   */
  public Money negate() {
    return new Money(Math.negateExact(amountMinor), currency);
  }

  /**
   * Returns the absolute amount.
   *
   * @return this amount without its sign
   * @throws ArithmeticException for the most negative {@code long}
   */
  public Money abs() {
    return amountMinor < 0 ? negate() : this;
  }

  /**
   * Multiplies by a factor, such as an interest or fee rate, rounding half to even.
   *
   * <p>Banker's rounding avoids the upward bias that half-up rounding adds over many operations.
   *
   * @param factor the factor
   * @return the product, rounded to whole minor units
   * @throws ArithmeticException if the product does not fit in a {@code long}
   */
  public Money times(BigDecimal factor) {
    BigDecimal product = BigDecimal.valueOf(amountMinor).multiply(factor);
    return new Money(product.setScale(0, RoundingMode.HALF_EVEN).longValueExact(), currency);
  }

  /**
   * Splits this amount in proportion to the given ratios without losing or creating a minor unit.
   *
   * <p>Each part first gets its share rounded towards zero; the minor units left over then go, one
   * each, to the parts with the largest remainders (ties to the earlier part). Splitting 1.00 in
   * three gives 0.34, 0.33 and 0.33.
   *
   * @param ratios one non-negative weight per part, at least one of them positive
   * @return one amount per ratio, in the same order, adding up exactly to this amount
   * @throws IllegalArgumentException if there are no ratios, a ratio is negative, or all are zero
   */
  public List<Money> allocate(long... ratios) {
    if (ratios.length == 0) {
      throw new IllegalArgumentException("At least one ratio is needed");
    }
    if (Arrays.stream(ratios).anyMatch(ratio -> ratio < 0)) {
      throw new IllegalArgumentException("Ratios must not be negative");
    }
    BigInteger total = BigInteger.ZERO;
    for (long ratio : ratios) {
      total = total.add(BigInteger.valueOf(ratio));
    }
    if (total.signum() == 0) {
      throw new IllegalArgumentException("At least one ratio must be positive");
    }

    BigInteger amount = BigInteger.valueOf(amountMinor).abs();
    long[] shares = new long[ratios.length];
    BigInteger[] remainders = new BigInteger[ratios.length];
    long allocated = 0;
    for (int i = 0; i < ratios.length; i++) {
      BigInteger[] division =
          amount.multiply(BigInteger.valueOf(ratios[i])).divideAndRemainder(total);
      shares[i] = division[0].longValueExact();
      remainders[i] = division[1];
      allocated += shares[i];
    }

    List<Integer> byRemainder = new ArrayList<>();
    for (int i = 0; i < ratios.length; i++) {
      byRemainder.add(i);
    }
    byRemainder.sort(
        Comparator.comparing((Integer i) -> remainders[i]).reversed().thenComparing(i -> i));
    long leftOver = amount.longValueExact() - allocated;
    for (int i = 0; i < leftOver; i++) {
      shares[byRemainder.get(i)]++;
    }

    int sign = Long.signum(amountMinor);
    List<Money> parts = new ArrayList<>(ratios.length);
    for (long share : shares) {
      parts.add(new Money(sign < 0 ? -share : share, currency));
    }
    return Collections.unmodifiableList(parts);
  }

  /**
   * Returns the sign of the amount.
   *
   * @return -1, 0 or 1
   */
  public int signum() {
    return Long.signum(amountMinor);
  }

  /**
   * Tells whether the amount is zero.
   *
   * @return {@code true} for zero minor units
   */
  public boolean isZero() {
    return amountMinor == 0;
  }

  /**
   * Tells whether the amount is greater than zero.
   *
   * @return {@code true} for a positive amount
   */
  public boolean isPositive() {
    return amountMinor > 0;
  }

  /**
   * Tells whether the amount is less than zero.
   *
   * @return {@code true} for a negative amount
   */
  public boolean isNegative() {
    return amountMinor < 0;
  }

  /**
   * Compares with an amount in the same currency.
   *
   * @param other the amount to compare with
   * @return {@code true} if this amount is strictly greater
   * @throws CurrencyMismatchException if the currencies differ
   */
  public boolean isGreaterThan(Money other) {
    requireSameCurrency(other);
    return amountMinor > other.amountMinor;
  }

  /**
   * Compares with an amount in the same currency.
   *
   * @param other the amount to compare with
   * @return {@code true} if this amount is strictly less
   * @throws CurrencyMismatchException if the currencies differ
   */
  public boolean isLessThan(Money other) {
    requireSameCurrency(other);
    return amountMinor < other.amountMinor;
  }

  /**
   * Returns the amount in major units, with exactly as many decimals as the currency has.
   *
   * @return the amount as a decimal, for example {@code 1250.50} for 125050 EUR minor units
   */
  public BigDecimal toDecimal() {
    return BigDecimal.valueOf(amountMinor, minorDigits(currency));
  }

  /**
   * Returns the amount in major units followed by the currency code, for logs and messages.
   *
   * @return for example {@code 1250.50 EUR}
   */
  @Override
  public String toString() {
    return toDecimal().toPlainString() + " " + currency.getCurrencyCode();
  }

  /**
   * Fails unless the other amount is in this amount's currency.
   *
   * @param other the other amount
   */
  private void requireSameCurrency(Money other) {
    if (!currency.equals(other.currency)) {
      throw new CurrencyMismatchException(currency, other.currency);
    }
  }

  /**
   * Returns the number of minor digits of a currency.
   *
   * @param currency the currency, already checked to have minor units
   * @return 0, 2 or 3 for the currencies in use
   */
  private static int minorDigits(Currency currency) {
    return currency.getDefaultFractionDigits();
  }
}
