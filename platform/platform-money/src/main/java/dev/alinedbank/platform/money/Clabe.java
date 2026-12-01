package dev.alinedbank.platform.money;

import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * A Mexican CLABE (Clave Bancaria Estandarizada) whose check digit has been verified.
 *
 * <p>Eighteen digits: a three-digit bank code, a three-digit branch (plaza) code, an 11-digit
 * account number and a check digit. Banxico's check digit multiplies the first 17 digits by the
 * weights 3, 7, 1 (repeated), adds the products modulo 10 and takes the complement to 10.
 *
 * @param value the 18 digits, without spaces
 */
public record Clabe(String value) implements AccountIdentifier {

  /** Weights applied to the first 17 digits, repeated in this order. */
  private static final int[] WEIGHTS = {3, 7, 1};

  /** Eighteen digits. */
  private static final Pattern SHAPE = Pattern.compile("[0-9]{18}");

  /** Whitespace removed when normalizing user input. */
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  /** Length of the bank code. */
  private static final int BANK_LENGTH = 3;

  /** Length of the branch (plaza) code. */
  private static final int BRANCH_LENGTH = 3;

  /** Length of the account number. */
  private static final int ACCOUNT_LENGTH = 11;

  /**
   * Checks the value. Use {@link #parse(String)} for user input, which also removes spaces.
   *
   * @param value the 18 digits
   * @throws InvalidAccountIdentifierException if the value is not a valid CLABE
   */
  public Clabe {
    String problem = problemWith(value);
    if (problem != null) {
      throw new InvalidAccountIdentifierException(AccountIdentifierKind.CLABE, problem);
    }
  }

  /**
   * Parses user input, ignoring spaces.
   *
   * @param text the CLABE as typed or printed, for example {@code 032 180 00011835971 9}
   * @return the CLABE
   * @throws InvalidAccountIdentifierException if the text is not a valid CLABE
   */
  public static Clabe parse(String text) {
    return new Clabe(normalize(text));
  }

  /**
   * Tells whether user input is a valid CLABE, ignoring spaces.
   *
   * @param text the text to check
   * @return {@code true} if {@link #parse(String)} would accept it
   */
  public static boolean isValid(String text) {
    return problemWith(normalize(text)) == null;
  }

  /**
   * Builds a CLABE from its parts by computing the check digit.
   *
   * @param bankCode the three-digit bank code
   * @param branchCode the three-digit branch (plaza) code
   * @param accountNumber the 11-digit account number
   * @return the CLABE
   * @throws InvalidAccountIdentifierException if a part has the wrong length or is not numeric
   */
  public static Clabe of(String bankCode, String branchCode, String accountNumber) {
    requireDigits(bankCode, BANK_LENGTH, "bank code");
    requireDigits(branchCode, BRANCH_LENGTH, "branch code");
    requireDigits(accountNumber, ACCOUNT_LENGTH, "account number");
    String body = bankCode + branchCode + accountNumber;
    return new Clabe(body + checkDigitOf(body));
  }

  @Override
  public AccountIdentifierKind kind() {
    return AccountIdentifierKind.CLABE;
  }

  /**
   * Returns the bank code.
   *
   * @return the first three digits, which identify the bank (for example {@code 032})
   */
  public String bankCode() {
    return value.substring(0, BANK_LENGTH);
  }

  /**
   * Returns the branch (plaza) code.
   *
   * @return digits four to six
   */
  public String branchCode() {
    return value.substring(BANK_LENGTH, BANK_LENGTH + BRANCH_LENGTH);
  }

  /**
   * Returns the account number.
   *
   * @return digits seven to seventeen
   */
  public String accountNumber() {
    return value.substring(BANK_LENGTH + BRANCH_LENGTH, value.length() - 1);
  }

  /**
   * Returns the check digit.
   *
   * @return the last digit, between 0 and 9
   */
  public int checkDigit() {
    return value.charAt(value.length() - 1) - '0';
  }

  @Override
  public String formatted() {
    return bankCode() + " " + branchCode() + " " + accountNumber() + " " + checkDigit();
  }

  /**
   * Returns the 18 digits, so the CLABE can be written wherever a string is expected.
   *
   * @return the same as {@link #value()}
   */
  @Override
  public String toString() {
    return value;
  }

  /**
   * Removes whitespace.
   *
   * @param text user input
   * @return the candidate 18 digits
   */
  private static String normalize(String text) {
    return WHITESPACE.matcher(text).replaceAll("");
  }

  /**
   * Explains why a candidate is not a valid CLABE.
   *
   * @param candidate the digits to check
   * @return the reason, or {@code null} if the candidate is valid
   */
  private static @Nullable String problemWith(String candidate) {
    if (!SHAPE.matcher(candidate).matches()) {
      return "a CLABE has 18 digits";
    }
    if (checkDigitOf(candidate.substring(0, 17)) != candidate.charAt(17) - '0') {
      return "wrong check digit";
    }
    return null;
  }

  /**
   * Computes Banxico's check digit.
   *
   * @param body the first 17 digits
   * @return the check digit
   */
  private static int checkDigitOf(String body) {
    int sum = 0;
    for (int i = 0; i < body.length(); i++) {
      sum += (body.charAt(i) - '0') * WEIGHTS[i % WEIGHTS.length] % 10;
    }
    return (10 - sum % 10) % 10;
  }

  /**
   * Fails unless a part has exactly the given number of digits.
   *
   * @param part the part to check
   * @param length the required number of digits
   * @param name the part's name, for the error message
   */
  private static void requireDigits(String part, int length, String name) {
    if (part.length() != length || !part.chars().allMatch(c -> c >= '0' && c <= '9')) {
      throw new InvalidAccountIdentifierException(
          AccountIdentifierKind.CLABE, "the " + name + " has " + length + " digits");
    }
  }
}
