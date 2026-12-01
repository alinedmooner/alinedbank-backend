package dev.alinedbank.platform.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.NumericChars;
import net.jqwik.api.constraints.StringLength;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClabeTest {

  @Test
  void acceptsTheBanxicoExampleAndExposesItsParts() {
    Clabe clabe = Clabe.parse("032 180 00011835971 9");

    assertThat(clabe.value()).isEqualTo("032180000118359719");
    assertThat(clabe.bankCode()).isEqualTo("032");
    assertThat(clabe.branchCode()).isEqualTo("180");
    assertThat(clabe.accountNumber()).isEqualTo("00011835971");
    assertThat(clabe.checkDigit()).isEqualTo(9);
    assertThat(clabe.formatted()).isEqualTo("032 180 00011835971 9");
    assertThat(clabe.masked()).isEqualTo("•••• 9719");
    assertThat(clabe.kind()).isEqualTo(AccountIdentifierKind.CLABE);
    assertThat(clabe).hasToString("032180000118359719");
    assertThat(Clabe.isValid("032180000118359719")).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "032180000118359718", // wrong check digit
        "03218000011835971", // 17 digits
        "0321800001183597190", // 19 digits
        "03218000011835971A", // not a digit
        ""
      })
  void rejectsInvalidClabes(String value) {
    assertThat(Clabe.isValid(value)).isFalse();
    assertThatThrownBy(() -> Clabe.parse(value))
        .isInstanceOf(InvalidAccountIdentifierException.class)
        .satisfies(failure ->
            assertThat(((InvalidAccountIdentifierException) failure).kind())
                .isEqualTo(AccountIdentifierKind.CLABE));
  }

  @Test
  void computesTheCheckDigitFromItsParts() {
    assertThat(Clabe.of("032", "180", "00011835971").value()).isEqualTo("032180000118359719");
    assertThatThrownBy(() -> Clabe.of("32", "180", "00011835971"))
        .isInstanceOf(InvalidAccountIdentifierException.class);
    assertThatThrownBy(() -> Clabe.of("032", "18", "00011835971"))
        .isInstanceOf(InvalidAccountIdentifierException.class);
    assertThatThrownBy(() -> Clabe.of("032", "180", "0001183597"))
        .isInstanceOf(InvalidAccountIdentifierException.class);
  }

  @Property
  void everyCombinationOfPartsGetsAValidClabe(
      @ForAll @NumericChars @StringLength(3) String bank,
      @ForAll @NumericChars @StringLength(3) String branch,
      @ForAll @NumericChars @StringLength(11) String account) {
    Clabe clabe = Clabe.of(bank, branch, account);

    assertThat(Clabe.isValid(clabe.value())).isTrue();
  }

  /** The weights 3, 7 and 1 are coprime with 10, so every single-digit change is detected. */
  @Property
  void anySingleDigitChangeIsDetected(
      @ForAll @NumericChars @StringLength(17) String digits,
      @ForAll @IntRange(min = 0, max = 17) int position,
      @ForAll @IntRange(min = 1, max = 9) int delta) {
    String valid =
        Clabe.of(digits.substring(0, 3), digits.substring(3, 6), digits.substring(6)).value();
    char changed = (char) ('0' + (valid.charAt(position) - '0' + delta) % 10);
    String corrupted = valid.substring(0, position) + changed + valid.substring(position + 1);

    assertThat(Clabe.isValid(corrupted)).isFalse();
  }
}
