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

class IbanTest {

  /** Published example IBANs, one per country family the bank deals with. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "ES9121000418450200051332",
        "DE89370400440532013000",
        "GB82WEST12345698765432",
        "FR1420041010050500013M02606",
        "NL91ABNA0417164300",
        "BR1800360305000010009795493C1",
        "NO9386011117947",
        "MT84MALT011000012345MTLCAST001S",
        "CH9300762011623852957"
      })
  void acceptsValidIbans(String value) {
    assertThat(Iban.isValid(value)).isTrue();
    assertThat(Iban.parse(value).value()).isEqualTo(value);
  }

  @Test
  void normalizesSpacesAndCase() {
    Iban iban = Iban.parse(" es91 2100 0418 4502 0005 1332 ");

    assertThat(iban.value()).isEqualTo("ES9121000418450200051332");
    assertThat(iban.countryCode()).isEqualTo("ES");
    assertThat(iban.checkDigits()).isEqualTo("91");
    assertThat(iban.bban()).isEqualTo("21000418450200051332");
    assertThat(iban.formatted()).isEqualTo("ES91 2100 0418 4502 0005 1332");
    assertThat(iban.masked()).isEqualTo("•••• 1332");
    assertThat(iban.kind()).isEqualTo(AccountIdentifierKind.IBAN);
    assertThat(iban).hasToString("ES9121000418450200051332");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ES9121000418450200051333", // wrong check digits
        "ES912100041845020005133", // too short for Spain
        "ES91210004184502000513321", // too long for Spain
        "US64SVBKUS6S3300958879", // country without IBANs
        "ES91-2100-0418-4502-0005-1332", // characters outside the alphabet
        "E", // too short to hold a country and check digits
        ""
      })
  void rejectsInvalidIbans(String value) {
    assertThat(Iban.isValid(value)).isFalse();
    assertThatThrownBy(() -> Iban.parse(value))
        .isInstanceOf(InvalidAccountIdentifierException.class)
        .satisfies(failure ->
            assertThat(((InvalidAccountIdentifierException) failure).kind())
                .isEqualTo(AccountIdentifierKind.IBAN));
  }

  @Test
  void computesCheckDigitsFromTheBban() {
    assertThat(Iban.fromBban("ES", "21000418450200051332").value())
        .isEqualTo("ES9121000418450200051332");
    assertThat(Iban.fromBban("de", "370400440532013000").value())
        .isEqualTo("DE89370400440532013000");
    assertThatThrownBy(() -> Iban.fromBban("ES", "2100"))
        .isInstanceOf(InvalidAccountIdentifierException.class);
    assertThatThrownBy(() -> Iban.fromBban("ESP", "21000418450200051332"))
        .isInstanceOf(InvalidAccountIdentifierException.class);
  }

  @Property
  void everySpanishBbanGetsAValidIban(@ForAll @NumericChars @StringLength(20) String bban) {
    Iban iban = Iban.fromBban("ES", bban);

    assertThat(Iban.isValid(iban.value())).isTrue();
    assertThat(iban.bban()).isEqualTo(bban);
  }

  /** ISO 7064 mod 97-10 detects every single-character substitution. */
  @Property
  void anySingleDigitChangeIsDetected(
      @ForAll @NumericChars @StringLength(20) String bban,
      @ForAll @IntRange(min = 4, max = 23) int position,
      @ForAll @IntRange(min = 1, max = 9) int delta) {
    String valid = Iban.fromBban("ES", bban).value();
    char original = valid.charAt(position);
    char changed = (char) ('0' + (original - '0' + delta) % 10);
    String corrupted = valid.substring(0, position) + changed + valid.substring(position + 1);

    assertThat(Iban.isValid(corrupted)).isFalse();
  }
}
