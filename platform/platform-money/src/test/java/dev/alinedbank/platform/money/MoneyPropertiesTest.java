package dev.alinedbank.platform.money;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;
import net.jqwik.api.constraints.Size;

/**
 * Laws that must hold for any amount, not just the examples in {@link MoneyTest}. Amounts stay
 * within a quadrillion minor units so that sums of three never overflow.
 */
class MoneyPropertiesTest {

  private static final long LIMIT = 1_000_000_000_000_000L;
  private static final Currency EUR = Currency.getInstance("EUR");

  @Property
  void additionIsCommutativeAndAssociative(
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long a,
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long b,
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long c) {
    Money x = Money.of(a, EUR);
    Money y = Money.of(b, EUR);
    Money z = Money.of(c, EUR);

    assertThat(x.plus(y)).isEqualTo(y.plus(x));
    assertThat(x.plus(y).plus(z)).isEqualTo(x.plus(y.plus(z)));
    assertThat(x.plus(Money.zero(EUR))).isEqualTo(x);
  }

  @Property
  void subtractionUndoesAddition(
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long a,
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long b) {
    Money x = Money.of(a, EUR);
    Money y = Money.of(b, EUR);

    assertThat(x.plus(y).minus(y)).isEqualTo(x);
    assertThat(x.minus(x).isZero()).isTrue();
    assertThat(x.plus(x.negate()).isZero()).isTrue();
  }

  @Property
  void decimalConversionRoundTripsInEveryCurrency(
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long amount,
      @ForAll("currencies") Currency currency) {
    Money money = Money.of(amount, currency);

    assertThat(Money.ofDecimal(money.toDecimal(), currency)).isEqualTo(money);
    assertThat(money.toDecimal().scale()).isEqualTo(currency.getDefaultFractionDigits());
  }

  @Property
  void multiplyingByOneChangesNothing(@ForAll @LongRange(min = -LIMIT, max = LIMIT) long amount) {
    Money money = Money.of(amount, EUR);

    assertThat(money.times(BigDecimal.ONE)).isEqualTo(money);
  }

  @Property
  void allocationKeepsEveryMinorUnit(
      @ForAll @LongRange(min = -LIMIT, max = LIMIT) long amount,
      @ForAll @Size(min = 1, max = 10) List<@IntRange(min = 0, max = 1_000) Integer> weights) {
    long total = weights.stream().mapToLong(Integer::longValue).sum();
    if (total == 0) {
      return;
    }
    Money money = Money.of(amount, EUR);
    long[] ratios = weights.stream().mapToLong(Integer::longValue).toArray();

    List<Money> parts = money.allocate(ratios);

    assertThat(parts).hasSize(ratios.length);
    assertThat(parts.stream().reduce(Money.zero(EUR), Money::plus)).isEqualTo(money);
    for (int i = 0; i < ratios.length; i++) {
      BigDecimal exact =
          BigDecimal.valueOf(amount)
              .multiply(BigDecimal.valueOf(ratios[i]))
              .divide(BigDecimal.valueOf(total), 10, java.math.RoundingMode.HALF_EVEN);
      BigDecimal difference = BigDecimal.valueOf(parts.get(i).amountMinor()).subtract(exact).abs();
      assertThat(difference).isLessThanOrEqualTo(BigDecimal.ONE);
    }
  }

  /** Currencies with zero, two and three minor digits. */
  @Provide
  Arbitrary<Currency> currencies() {
    return Arbitraries.of("EUR", "MXN", "JPY", "KWD", "USD", "BRL").map(Currency::getInstance);
  }
}
