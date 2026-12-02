package dev.alinedbank.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.money.Money;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Whether a credit transfer arriving from a rail is credited, and if not, the ISO 20022 reason the
 * rail is told: AM12 (invalid amount), AM03 (currency not allowed), AC01 (no such account), AC04
 * (closed account). A blocked account still receives money: blocking stops money leaving.
 */
class InboundDecisionTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Currency MXN = Currency.getInstance("MXN");

  @Test
  void anActiveOrBlockedAccountInTheSchemesCurrencyIsCredited() {
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(10_000, EUR)), account(EUR, "ACTIVE")))
        .isEmpty();
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(10_000, EUR)), account(EUR, "BLOCKED")))
        .isEmpty();
  }

  @Test
  void everyRefusalHasItsIsoReason() {
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(0, EUR)), account(EUR, "ACTIVE")))
        .contains("AM12");
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(100, MXN)), account(EUR, "ACTIVE")))
        .contains("AM03");
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(100, EUR)), null)).contains("AC01");
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(100, EUR)), account(MXN, "ACTIVE")))
        .contains("AM03");
    assertThat(InboundDecision.reasonToReject(sepa(Money.of(100, EUR)), account(EUR, "CLOSED")))
        .contains("AC04");
  }

  @Test
  void eachSchemeHasItsCurrency() {
    assertThat(Scheme.SEPA.currency()).isEqualTo(EUR);
    assertThat(Scheme.SPEI.currency()).isEqualTo(MXN);
  }

  private static InboundTransfer sepa(Money amount) {
    return new InboundTransfer(
        "msg-1", Scheme.SEPA, "ES8099990001450000000001", amount, "Acme SL", null, "Invoice 7");
  }

  private static CreditedAccount account(Currency currency, String status) {
    return new CreditedAccount(UUID.randomUUID(), UUID.randomUUID(), currency, status);
  }
}
