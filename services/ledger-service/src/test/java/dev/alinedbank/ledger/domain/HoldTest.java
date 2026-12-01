package dev.alinedbank.ledger.domain;

import static dev.alinedbank.ledger.domain.Accounts.EUR;
import static dev.alinedbank.ledger.domain.Accounts.MXN;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A hold reserves part of an account's available balance until it is captured, released or expires.
 * Placing one needs available funds; capturing debits at most the held amount and gives the rest
 * back; a resolved hold is never resolved again.
 */
class HoldTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");

  private final LedgerAccount ana = Accounts.customer(EUR, 1_000);
  private final LedgerAccount clearing = Accounts.system(EUR, "CLEARING", AccountClass.ASSET);

  @Test
  void placingAHoldReducesTheAvailableBalanceButNotTheLedgerBalance() {
    AccountBalance funded = AccountBalance.empty(ana).apply(Side.CREDIT, 5_000);

    AccountBalance held = Holds.place(funded, Money.of(4_000, EUR));

    assertThat(held.ledgerBalance()).isEqualTo(Money.of(5_000, EUR));
    assertThat(held.available()).isEqualTo(Money.of(2_000, EUR));
    assertThatThrownBy(() -> Holds.place(held, Money.of(2_001, EUR)))
        .hasFieldOrPropertyWithValue("code", "insufficient_funds");
  }

  @Test
  void placingAHoldChecksTheAmountAndTheAccount() {
    AccountBalance funded = AccountBalance.empty(ana).apply(Side.CREDIT, 5_000);

    assertThatThrownBy(() -> Holds.place(funded, Money.of(0, EUR)))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() -> Holds.place(funded, Money.of(1, MXN)))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(
            () -> Holds.place(AccountBalance.empty(Accounts.blocked(ana)), Money.of(1, EUR)))
        .hasFieldOrPropertyWithValue("code", "account_not_open");
  }

  @Test
  void anActiveHoldIsCapturedForAtMostItsAmount() {
    Hold hold = hold(4_000);

    JournalTransaction capture =
        hold.capture(
            UUID.randomUUID(), "card:auth-1:capture", Money.of(3_500, EUR), ana, clearing, NOW);

    assertThat(capture.type()).isEqualTo(Hold.CAPTURE_TYPE);
    assertThat(capture.entries())
        .containsExactly(
            new Entry(1, ana.id(), Side.DEBIT, Money.of(3_500, EUR)),
            new Entry(2, clearing.id(), Side.CREDIT, Money.of(3_500, EUR)));
    assertThat(capture.externalRef()).isEqualTo("auth-1");
    assertThatThrownBy(
            () -> hold.capture(UUID.randomUUID(), "k", Money.of(4_001, EUR), ana, clearing, NOW))
        .hasFieldOrPropertyWithValue("code", "capture_exceeds_hold");
  }

  @Test
  void capturingReleasesTheWholeHoldAndDebitsTheCapturedAmount() {
    AccountBalance held =
        Holds.place(AccountBalance.empty(ana).apply(Side.CREDIT, 5_000), Money.of(4_000, EUR));
    Hold hold = hold(4_000);
    JournalTransaction capture =
        hold.capture(UUID.randomUUID(), "k", Money.of(3_500, EUR), ana, clearing, NOW);

    AccountBalance after =
        requireNonNull(
            Postings.apply(
                    Map.of(
                        ana.id(), held.release(hold.amount().amountMinor()),
                        clearing.id(), AccountBalance.empty(clearing)),
                    capture)
                .get(ana.id()));

    assertThat(after.heldMinor()).isZero();
    assertThat(after.ledgerBalance()).isEqualTo(Money.of(1_500, EUR));
    assertThat(after.available()).isEqualTo(Money.of(2_500, EUR));
  }

  @Test
  void aResolvedHoldIsNeverResolvedAgain() {
    Hold hold = hold(4_000);
    Hold released = hold.resolve(HoldStatus.RELEASED, null);

    assertThat(hold.isActive()).isTrue();
    assertThat(released.isActive()).isFalse();
    assertThat(released.status()).isEqualTo(HoldStatus.RELEASED);
    assertThatThrownBy(() -> released.resolve(HoldStatus.EXPIRED, null))
        .hasFieldOrPropertyWithValue("code", "hold_not_active");
    assertThatThrownBy(
            () -> released.capture(UUID.randomUUID(), "k", Money.of(1, EUR), ana, clearing, NOW))
        .hasFieldOrPropertyWithValue("code", "hold_not_active");
    UUID captureId = UUID.randomUUID();
    assertThat(hold.resolve(HoldStatus.CAPTURED, captureId).captureTransactionId())
        .isEqualTo(captureId);
  }

  @Test
  void aHoldIsConsistentFromBirth() {
    assertThatThrownBy(() -> hold(0)).hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() ->
            new Hold(
                UUID.randomUUID(),
                "k",
                ana.id(),
                Money.of(1, EUR),
                null,
                NOW,
                NOW,
                HoldStatus.ACTIVE,
                null))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() ->
            new Hold(
                UUID.randomUUID(),
                "k",
                ana.id(),
                Money.of(1, EUR),
                null,
                NOW,
                NOW.plusSeconds(60),
                HoldStatus.CAPTURED,
                null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> hold(1).resolve(HoldStatus.ACTIVE, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aRetryOfThePlacementIsRecognised() {
    Hold first = hold(4_000);
    Hold retry =
        new Hold(
            UUID.randomUUID(),
            first.idempotencyKey(),
            ana.id(),
            Money.of(4_000, EUR),
            "auth-1",
            NOW.plusSeconds(3),
            first.expiresAt(),
            HoldStatus.ACTIVE,
            null);
    Hold other =
        new Hold(
            UUID.randomUUID(),
            first.idempotencyKey(),
            ana.id(),
            Money.of(4_001, EUR),
            "auth-1",
            NOW,
            first.expiresAt(),
            HoldStatus.ACTIVE,
            null);

    assertThat(first.samePlacementAs(retry)).isTrue();
    assertThat(first.samePlacementAs(other)).isFalse();
  }

  private Hold hold(long amountMinor) {
    return new Hold(
        UUID.randomUUID(),
        "card:auth-1:hold",
        ana.id(),
        Money.of(amountMinor, EUR),
        "auth-1",
        NOW,
        NOW.plusSeconds(7 * 24 * 3600),
        HoldStatus.ACTIVE,
        null);
  }
}
