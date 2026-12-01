package dev.alinedbank.platform.money;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * An International Bank Account Number (ISO 13616) whose length and ISO 7064 mod 97-10 check digits
 * have been verified.
 *
 * <p>The accepted countries are those of the SEPA scheme plus Brazil, the same table the front-end
 * uses. A country outside the table is rejected rather than accepted unchecked.
 *
 * @param value the IBAN in electronic format: upper case, no spaces
 */
public record Iban(String value) implements AccountIdentifier {

  /** IBAN length per country (ISO 3166 alpha-2), from the SWIFT IBAN registry. */
  private static final Map<String, Integer> LENGTHS =
      Map.ofEntries(
          Map.entry("AD", 24),
          Map.entry("AT", 20),
          Map.entry("BE", 16),
          Map.entry("BG", 22),
          Map.entry("BR", 29),
          Map.entry("CH", 21),
          Map.entry("CY", 28),
          Map.entry("CZ", 24),
          Map.entry("DE", 22),
          Map.entry("DK", 18),
          Map.entry("EE", 20),
          Map.entry("ES", 24),
          Map.entry("FI", 18),
          Map.entry("FR", 27),
          Map.entry("GB", 22),
          Map.entry("GI", 23),
          Map.entry("GR", 27),
          Map.entry("HR", 21),
          Map.entry("HU", 28),
          Map.entry("IE", 22),
          Map.entry("IS", 26),
          Map.entry("IT", 27),
          Map.entry("LI", 21),
          Map.entry("LT", 20),
          Map.entry("LU", 20),
          Map.entry("LV", 21),
          Map.entry("MC", 27),
          Map.entry("MT", 31),
          Map.entry("NL", 18),
          Map.entry("NO", 15),
          Map.entry("PL", 28),
          Map.entry("PT", 25),
          Map.entry("RO", 24),
          Map.entry("SE", 24),
          Map.entry("SI", 19),
          Map.entry("SK", 24),
          Map.entry("SM", 27),
          Map.entry("VA", 22));

  /** Shape of an electronic IBAN: country letters, check digits, then letters and digits. */
  private static final Pattern SHAPE = Pattern.compile("[A-Z]{2}[0-9]{2}[A-Z0-9]+");

  /** Shape of a basic bank account number. */
  private static final Pattern BBAN = Pattern.compile("[A-Z0-9]+");

  /** Shape of an ISO 3166 alpha-2 country code. */
  private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");

  /** Whitespace removed when normalizing user input. */
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  /** Size of the groups in the printed form. */
  private static final int GROUP = 4;

  /**
   * Checks the value. Use {@link #parse(String)} for user input, which also normalizes it.
   *
   * @param value the IBAN in electronic format
   * @throws InvalidAccountIdentifierException if the value is not a valid IBAN
   */
  public Iban {
    String problem = problemWith(value);
    if (problem != null) {
      throw new InvalidAccountIdentifierException(AccountIdentifierKind.IBAN, problem);
    }
  }

  /**
   * Parses user input, ignoring spaces and case.
   *
   * @param text the IBAN as typed or printed, for example {@code es91 2100 0418 4502 0005 1332}
   * @return the IBAN
   * @throws InvalidAccountIdentifierException if the text is not a valid IBAN
   */
  public static Iban parse(String text) {
    return new Iban(normalize(text));
  }

  /**
   * Tells whether user input is a valid IBAN, ignoring spaces and case.
   *
   * @param text the text to check
   * @return {@code true} if {@link #parse(String)} would accept it
   */
  public static boolean isValid(String text) {
    return problemWith(normalize(text)) == null;
  }

  /**
   * Builds the IBAN of a national account number by computing its check digits.
   *
   * @param countryCode the ISO 3166 alpha-2 country code, in any case
   * @param bban the basic bank account number, with the length the country requires
   * @return the IBAN
   * @throws InvalidAccountIdentifierException if the country is not supported or the BBAN does not
   *     fit it
   */
  public static Iban fromBban(String countryCode, String bban) {
    String country = countryCode.toUpperCase(Locale.ROOT);
    String account = normalize(bban);
    if (!COUNTRY.matcher(country).matches() || !LENGTHS.containsKey(country)) {
      throw new InvalidAccountIdentifierException(
          AccountIdentifierKind.IBAN, "unsupported country " + countryCode);
    }
    if (!BBAN.matcher(account).matches() || account.length() != LENGTHS.get(country) - 4) {
      throw new InvalidAccountIdentifierException(
          AccountIdentifierKind.IBAN, "the account number does not fit " + country);
    }
    int check = 98 - mod97(account + country + "00");
    return new Iban(country + (check < 10 ? "0" : "") + check + account);
  }

  @Override
  public AccountIdentifierKind kind() {
    return AccountIdentifierKind.IBAN;
  }

  /**
   * Returns the country that issued the account.
   *
   * @return the ISO 3166 alpha-2 country code, for example {@code ES}
   */
  public String countryCode() {
    return value.substring(0, 2);
  }

  /**
   * Returns the two check digits.
   *
   * @return the check digits, for example {@code 91}
   */
  public String checkDigits() {
    return value.substring(2, 4);
  }

  /**
   * Returns the national part of the IBAN.
   *
   * @return the basic bank account number, for example {@code 21000418450200051332}
   */
  public String bban() {
    return value.substring(4);
  }

  @Override
  public String formatted() {
    StringBuilder printed = new StringBuilder(value.length() + value.length() / GROUP);
    for (int i = 0; i < value.length(); i += GROUP) {
      if (i > 0) {
        printed.append(' ');
      }
      printed.append(value, i, Math.min(i + GROUP, value.length()));
    }
    return printed.toString();
  }

  /**
   * Returns the electronic format, so the IBAN can be written wherever a string is expected.
   *
   * @return the same as {@link #value()}
   */
  @Override
  public String toString() {
    return value;
  }

  /**
   * Removes whitespace and converts to upper case.
   *
   * @param text user input
   * @return the candidate electronic format
   */
  private static String normalize(String text) {
    return WHITESPACE.matcher(text).replaceAll("").toUpperCase(Locale.ROOT);
  }

  /**
   * Explains why a candidate is not a valid IBAN.
   *
   * @param candidate the electronic format to check
   * @return the reason, or {@code null} if the candidate is valid
   */
  private static @Nullable String problemWith(String candidate) {
    if (!SHAPE.matcher(candidate).matches()) {
      return "not in IBAN format";
    }
    Integer length = LENGTHS.get(candidate.substring(0, 2));
    if (length == null) {
      return "unsupported country " + candidate.substring(0, 2);
    }
    if (candidate.length() != length) {
      return "wrong length for " + candidate.substring(0, 2);
    }
    if (mod97(candidate.substring(4) + candidate.substring(0, 4)) != 1) {
      return "wrong check digits";
    }
    return null;
  }

  /**
   * Computes the remainder modulo 97 of the number obtained by replacing every letter with two
   * digits (A = 10 … Z = 35), one character at a time so no big number is needed.
   *
   * @param text upper-case letters and digits
   * @return the remainder, between 0 and 96
   */
  private static int mod97(String text) {
    int remainder = 0;
    for (int i = 0; i < text.length(); i++) {
      int digit = Character.digit(text.charAt(i), 36);
      remainder = (digit < 10 ? remainder * 10 + digit : remainder * 100 + digit) % 97;
    }
    return remainder;
  }
}
