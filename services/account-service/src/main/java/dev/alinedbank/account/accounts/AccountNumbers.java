package dev.alinedbank.account.accounts;

import dev.alinedbank.platform.money.Clabe;
import dev.alinedbank.platform.money.Iban;

/**
 * Builds the domestic number of a new account from the bank's codes and a sequential number: an
 * IBAN in Spain, with the national check digits in its BBAN, and a CLABE in Mexico.
 */
public final class AccountNumbers {

  /**
   * Weights of the Spanish check digit over bank and branch, which are padded with "00" in front.
   */
  private static final int[] SPANISH_WEIGHTS = {1, 2, 4, 8, 5, 10, 9, 7, 3, 6};

  /** Largest Spanish account number: ten digits. */
  private static final long MAX_SPANISH = 9_999_999_999L;

  /** Largest Mexican account number: eleven digits. */
  private static final long MAX_MEXICAN = 99_999_999_999L;

  /** Not instantiable. */
  private AccountNumbers() {}

  /**
   * Builds a Spanish IBAN: {@code ES} + IBAN check digits + bank + branch + national check digits +
   * account number.
   *
   * @param bankCode the bank's four digits (entidad)
   * @param branchCode the branch's four digits (oficina)
   * @param accountNumber the account number, at most ten digits
   * @return the IBAN
   * @throws IllegalArgumentException if a code or the number does not fit
   */
  public static Iban spanishIban(String bankCode, String branchCode, long accountNumber) {
    requireDigits(bankCode, 4, "bank code");
    requireDigits(branchCode, 4, "branch code");
    String number = padded(accountNumber, MAX_SPANISH, 10);
    String check = "" + spanishCheckDigit("00" + bankCode + branchCode) + spanishCheckDigit(number);
    return Iban.fromBban("ES", bankCode + branchCode + check + number);
  }

  /**
   * Builds a CLABE: bank + plaza + account number + check digit.
   *
   * @param bankCode the bank's three digits
   * @param plazaCode the plaza's three digits
   * @param accountNumber the account number, at most eleven digits
   * @return the CLABE
   * @throws IllegalArgumentException if a code or the number does not fit
   */
  public static Clabe clabe(String bankCode, String plazaCode, long accountNumber) {
    requireDigits(bankCode, 3, "bank code");
    requireDigits(plazaCode, 3, "plaza code");
    return Clabe.of(bankCode, plazaCode, padded(accountNumber, MAX_MEXICAN, 11));
  }

  /**
   * Computes one Spanish check digit over ten digits.
   *
   * @param tenDigits the digits
   * @return the check digit
   */
  private static int spanishCheckDigit(String tenDigits) {
    int sum = 0;
    for (int i = 0; i < SPANISH_WEIGHTS.length; i++) {
      sum += (tenDigits.charAt(i) - '0') * SPANISH_WEIGHTS[i];
    }
    int digit = 11 - sum % 11;
    return digit == 11 ? 0 : digit == 10 ? 1 : digit;
  }

  /**
   * Writes an account number with leading zeros.
   *
   * @param number the number
   * @param max the largest allowed
   * @param width the number of digits
   * @return the digits
   */
  private static String padded(long number, long max, int width) {
    if (number < 1 || number > max) {
      throw new IllegalArgumentException("Account numbers go from 1 to " + max + ": " + number);
    }
    return String.format(java.util.Locale.ROOT, "%0" + width + "d", number);
  }

  /**
   * Fails unless a code has exactly the given number of digits.
   *
   * @param code the code
   * @param length the expected number of digits
   * @param what what the code is, for the message
   */
  private static void requireDigits(String code, int length, String what) {
    if (code.length() != length || !code.chars().allMatch(Character::isDigit)) {
      throw new IllegalArgumentException("A " + what + " has " + length + " digits: " + code);
    }
  }
}
