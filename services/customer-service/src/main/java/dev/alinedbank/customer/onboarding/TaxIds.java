package dev.alinedbank.customer.onboarding;

import java.util.regex.Pattern;

/**
 * Tax identifiers per market: a Spanish DNI or NIE with its control letter, a Mexican CURP with its
 * shape and check digit.
 */
public final class TaxIds {

  /** Control letters of a DNI or NIE, by the number modulo 23. */
  private static final String DNI_LETTERS = "TRWAGMYFPDXBNJZSQVHLCKE";

  /** A DNI: eight digits and a letter. */
  private static final Pattern DNI = Pattern.compile("\\d{8}[A-Z]");

  /** A NIE: X, Y or Z, seven digits and a letter. */
  private static final Pattern NIE = Pattern.compile("[XYZ]\\d{7}[A-Z]");

  /**
   * A CURP: four letters, the date of birth, sex, state, three consonants, a differentiator and a
   * check digit.
   */
  private static final Pattern CURP =
      Pattern.compile("[A-Z][AEIOUX][A-Z]{2}\\d{6}[HM][A-Z]{2}[B-DF-HJ-NP-TV-Z]{3}[A-Z0-9]\\d");

  /** Characters of a CURP, in the order that gives their values for the check digit. */
  private static final String CURP_CHARACTERS = "0123456789ABCDEFGHIJKLMNÑOPQRSTUVWXYZ";

  /** Not instantiable. */
  private TaxIds() {}

  /**
   * Checks a tax identifier.
   *
   * @param market {@code ES} or {@code MX}
   * @param taxId the identifier, upper case without spaces
   * @return whether it is valid in the market
   */
  public static boolean isValid(String market, String taxId) {
    return switch (market) {
      case "ES" -> isDniOrNie(taxId);
      case "MX" -> isCurp(taxId);
      default -> false;
    };
  }

  /**
   * Checks a DNI or NIE: the letter is the number modulo 23, with X, Y and Z of a NIE read as 0, 1
   * and 2.
   *
   * @param taxId the identifier
   * @return whether it is valid
   */
  private static boolean isDniOrNie(String taxId) {
    if (!DNI.matcher(taxId).matches() && !NIE.matcher(taxId).matches()) {
      return false;
    }
    String digits = taxId.substring(0, 8).replace('X', '0').replace('Y', '1').replace('Z', '2');
    return DNI_LETTERS.charAt(Integer.parseInt(digits) % 23) == taxId.charAt(8);
  }

  /**
   * Checks a CURP: its shape, then its last digit against the weighted sum of the others.
   *
   * @param taxId the identifier
   * @return whether it is valid
   */
  private static boolean isCurp(String taxId) {
    if (!CURP.matcher(taxId).matches()) {
      return false;
    }
    int sum = 0;
    for (int i = 0; i < 17; i++) {
      sum += CURP_CHARACTERS.indexOf(taxId.charAt(i)) * (18 - i);
    }
    return (10 - sum % 10) % 10 == taxId.charAt(17) - '0';
  }
}
