package dev.alinedbank.platform.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class MoneyTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Currency MXN = Currency.getInstance("MXN");
  private static final Currency JPY = Currency.getInstance("JPY");
  private static final Currency KWD = Currency.getInstance("KWD");

  @Test
  void holdsAnAmountInMinorUnitsAndItsCurrency() {
    Money money = Money.of(125_050, "EUR");

    assertThat(money.amountMinor()).isEqualTo(125_050);
    assertThat(money.currency()).isEqualTo(EUR);
    assertThat(money).isEqualTo(Money.of(125_050, EUR));
    assertThat(money).hasToString("1250.50 EUR");
  }

  @Test
  void rejectsCurrenciesWithoutMinorUnits() {
    assertThatThrownBy(() -> Money.of(1, "XAU"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("XAU");
    assertThatThrownBy(() -> Money.of(1, "EURO")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void addsAndSubtractsInTheSameCurrency() {
    Money ten = Money.of(1_000, EUR);
    Money three = Money.of(300, EUR);

    assertThat(ten.plus(three)).isEqualTo(Money.of(1_300, EUR));
    assertThat(ten.minus(three)).isEqualTo(Money.of(700, EUR));
    assertThat(three.minus(ten)).isEqualTo(Money.of(-700, EUR));
  }

  @Test
  void refusesToMixCurrencies() {
    assertThatThrownBy(() -> Money.of(1, EUR).plus(Money.of(1, MXN)))
        .isInstanceOf(CurrencyMismatchException.class)
        .hasMessageContaining("EUR")
        .hasMessageContaining("MXN");
    assertThatThrownBy(() -> Money.of(1, EUR).minus(Money.of(1, MXN)))
        .isInstanceOf(CurrencyMismatchException.class);
    assertThatThrownBy(() -> Money.of(1, EUR).isGreaterThan(Money.of(1, MXN)))
        .isInstanceOf(CurrencyMismatchException.class);
  }

  @Test
  void failsInsteadOfOverflowing() {
    Money max = Money.of(Long.MAX_VALUE, EUR);
    Money min = Money.of(Long.MIN_VALUE, EUR);

    assertThatThrownBy(() -> max.plus(Money.of(1, EUR))).isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> min.minus(Money.of(1, EUR))).isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(min::negate).isInstanceOf(ArithmeticException.class);
  }

  @Test
  void knowsItsSignAndComparesWithinACurrency() {
    Money zero = Money.zero(EUR);
    Money one = Money.of(1, EUR);
    Money minusOne = Money.of(-1, EUR);

    assertThat(zero.isZero()).isTrue();
    assertThat(one.isPositive()).isTrue();
    assertThat(minusOne.isNegative()).isTrue();
    assertThat(zero.isPositive()).isFalse();
    assertThat(zero.isNegative()).isFalse();
    assertThat(one.signum()).isEqualTo(1);
    assertThat(minusOne.negate()).isEqualTo(one);
    assertThat(minusOne.abs()).isEqualTo(one);
    assertThat(one.abs()).isEqualTo(one);
    assertThat(one.isGreaterThan(zero)).isTrue();
    assertThat(zero.isGreaterThan(one)).isFalse();
    assertThat(minusOne.isLessThan(zero)).isTrue();
    assertThat(zero.isLessThan(minusOne)).isFalse();
  }

  @Test
  void convertsToAndFromDecimalsWithTheCurrencyDigits() {
    assertThat(Money.of(125_050, EUR).toDecimal()).isEqualByComparingTo("1250.50");
    assertThat(Money.of(125_050, EUR).toDecimal().scale()).isEqualTo(2);
    assertThat(Money.of(1_250, JPY).toDecimal()).isEqualByComparingTo("1250");
    assertThat(Money.of(1_250_500, KWD).toDecimal()).isEqualByComparingTo("1250.500");

    assertThat(Money.ofDecimal(new BigDecimal("1250.5"), EUR)).isEqualTo(Money.of(125_050, EUR));
    assertThat(Money.ofDecimal(new BigDecimal("-0.01"), EUR)).isEqualTo(Money.of(-1, EUR));
    assertThat(Money.ofDecimal(new BigDecimal("1.250"), KWD)).isEqualTo(Money.of(1_250, KWD));
  }

  @Test
  void neverRoundsSilentlyWhenParsingADecimal() {
    assertThatThrownBy(() -> Money.ofDecimal(new BigDecimal("0.001"), EUR))
        .isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> Money.ofDecimal(new BigDecimal("0.5"), JPY))
        .isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> Money.ofDecimal(new BigDecimal("1E30"), EUR))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void multipliesWithBankersRounding() {
    assertThat(Money.of(5, EUR).times(new BigDecimal("0.5"))).isEqualTo(Money.of(2, EUR));
    assertThat(Money.of(15, EUR).times(new BigDecimal("0.5"))).isEqualTo(Money.of(8, EUR));
    assertThat(Money.of(-15, EUR).times(new BigDecimal("0.5"))).isEqualTo(Money.of(-8, EUR));
    assertThat(Money.of(10_000, EUR).times(new BigDecimal("0.0125"))).isEqualTo(Money.of(125, EUR));
  }

  @Test
  void allocatesWithoutLosingAMinorUnit() {
    assertThat(Money.of(100, EUR).allocate(1, 1, 1))
        .containsExactly(Money.of(34, EUR), Money.of(33, EUR), Money.of(33, EUR));
    assertThat(Money.of(5, EUR).allocate(3, 7)).containsExactly(Money.of(2, EUR), Money.of(3, EUR));
    assertThat(Money.of(-100, EUR).allocate(1, 1, 1))
        .containsExactly(Money.of(-34, EUR), Money.of(-33, EUR), Money.of(-33, EUR));
    assertThat(Money.of(0, EUR).allocate(1, 2)).containsExactly(Money.zero(EUR), Money.zero(EUR));
  }

  @Test
  void rejectsMeaninglessAllocations() {
    Money money = Money.of(100, EUR);

    assertThatThrownBy(money::allocate).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> money.allocate(1, -1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> money.allocate(0, 0)).isInstanceOf(IllegalArgumentException.class);
  }
}
