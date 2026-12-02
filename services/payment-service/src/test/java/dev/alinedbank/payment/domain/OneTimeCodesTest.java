package dev.alinedbank.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.money.Money;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * One-time codes with dynamic linking: a code is bound to one payment, its amount and its payee, so
 * it confirms exactly what the customer saw and nothing else.
 */
class OneTimeCodesTest {

  private final OneTimeCodes codes =
      new OneTimeCodes("a-key-for-tests-only-32-bytes-long".getBytes(StandardCharsets.UTF_8));
  private final UUID payment = UUID.randomUUID();
  private final Money amount = Money.of(2_500, "EUR");

  @Test
  void aCodeHasSixDigits() {
    Random random = new Random(7);
    for (int i = 0; i < 200; i++) {
      assertThat(codes.newCode(random)).matches("\\d{6}");
    }
  }

  @Test
  void aCodeConfirmsItsPaymentAmountAndPayeeOnly() {
    String bound = codes.bind(payment, amount, "Luis Demo", "042517");

    assertThat(codes.matches(bound, payment, amount, "Luis Demo", "042517")).isTrue();
    assertThat(codes.matches(bound, payment, amount, "Luis Demo", "042518")).isFalse();
    assertThat(codes.matches(bound, payment, Money.of(2_501, "EUR"), "Luis Demo", "042517"))
        .isFalse();
    assertThat(codes.matches(bound, payment, Money.of(2_500, "MXN"), "Luis Demo", "042517"))
        .isFalse();
    assertThat(codes.matches(bound, payment, amount, "Mallory", "042517")).isFalse();
    assertThat(codes.matches(bound, UUID.randomUUID(), amount, "Luis Demo", "042517")).isFalse();
  }

  @Test
  void theBindingRevealsNeitherTheCodeNorDependsOnAnotherKey() {
    String bound = codes.bind(payment, amount, "Luis Demo", "042517");
    OneTimeCodes otherKey =
        new OneTimeCodes("another-key-for-tests-32-bytes-xx".getBytes(StandardCharsets.UTF_8));

    assertThat(bound).doesNotContain("042517").matches("[0-9a-f]{64}");
    assertThat(otherKey.matches(bound, payment, amount, "Luis Demo", "042517")).isFalse();
    assertThat(codes.matches("not-hex", payment, amount, "Luis Demo", "042517")).isFalse();
  }
}
