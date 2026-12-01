package dev.alinedbank.account.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.money.Clabe;
import dev.alinedbank.platform.money.Iban;
import org.junit.jupiter.api.Test;

/**
 * Account numbers: a Spanish account gets an IBAN whose BBAN carries the national check digits, a
 * Mexican account a CLABE with its check digit; both are built from the bank's codes and a
 * sequential account number.
 */
class AccountNumbersTest {

  @Test
  void aSpanishAccountGetsAnIbanWithItsNationalCheckDigits() {
    Iban iban = AccountNumbers.spanishIban("2100", "0418", 200_051_332L);

    assertThat(iban.value()).isEqualTo("ES9121000418450200051332");
    assertThat(AccountNumbers.spanishIban("9999", "0001", 1L).value()).startsWith("ES").hasSize(24);
    assertThat(Iban.isValid(AccountNumbers.spanishIban("9999", "0001", 9_999_999_999L).value()))
        .isTrue();
  }

  @Test
  void aMexicanAccountGetsAClabeWithItsCheckDigit() {
    Clabe clabe = AccountNumbers.clabe("002", "010", 7_777_777_777L);

    assertThat(clabe.value()).isEqualTo("002010077777777771");
    assertThat(Clabe.isValid(AccountNumbers.clabe("999", "180", 1L).value())).isTrue();
  }

  @Test
  void accountNumbersFitTheirFormat() {
    assertThatThrownBy(() -> AccountNumbers.spanishIban("9999", "0001", 10_000_000_000L))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AccountNumbers.clabe("999", "180", 100_000_000_000L))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AccountNumbers.spanishIban("99", "0001", 1L))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
