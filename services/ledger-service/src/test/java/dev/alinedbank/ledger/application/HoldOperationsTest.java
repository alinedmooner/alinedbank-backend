package dev.alinedbank.ledger.application;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.ledger.application.HoldOperations.CaptureHold;
import dev.alinedbank.ledger.application.HoldOperations.CaptureResult;
import dev.alinedbank.ledger.application.HoldOperations.HoldResult;
import dev.alinedbank.ledger.application.HoldOperations.PlaceHold;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.HoldStatus;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Holds on an in-memory ledger, with every race decided on purpose: a concurrent request may place,
 * capture, release or expire the same hold while this one waits for its locks, and the answer is
 * then the one a retry or a loser gets.
 */
class HoldOperationsTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");
  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Instant IN_A_WEEK = NOW.plus(Duration.ofDays(7));

  private final LedgerAccount ana =
      new LedgerAccount(
          UUID.randomUUID(),
          "CUS.ANA",
          "CUSTOMER",
          AccountClass.LIABILITY,
          EUR,
          UUID.randomUUID(),
          0,
          AccountStatus.OPEN);
  private final LedgerAccount clearing =
      new LedgerAccount(
          UUID.randomUUID(),
          "EUR.CLEARING",
          "CLEARING",
          AccountClass.ASSET,
          EUR,
          null,
          0,
          AccountStatus.OPEN);

  private final InMemoryLedger ledger = new InMemoryLedger();
  private final InMemoryHolds store = new InMemoryHolds(ledger);
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final HoldOperations holds =
      new HoldOperations(store, ledger, ledger, clock, new TimeOrderedIds(clock), (t, b) -> {});

  @BeforeEach
  void openAndFund() {
    ledger.open(ana);
    ledger.open(clearing);
    ledger.balances.put(
        ana.id(), requireNonNull(ledger.balances.get(ana.id())).apply(Side.CREDIT, 10_000));
  }

  @Test
  void aPlacementIsIdempotentByKey() {
    HoldResult first = holds.place(place("card:1", 4_000));

    assertThat(holds.place(place("card:1", 4_000))).isEqualTo(new HoldResult(first.hold(), true));
    assertThatThrownBy(() -> holds.place(place("card:1", 4_001)))
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused");
    assertThatThrownBy(() ->
            holds.place(
                new PlaceHold("card:2", UUID.randomUUID(), Money.of(1, EUR), IN_A_WEEK, null)))
        .hasFieldOrPropertyWithValue("code", "account_not_found");
  }

  @Test
  void aPlacementThatAConcurrentRequestMadeWhileThisOneWaitedIsReturned() {
    ledger.whileLocking(() -> store.place(hold("card:1", 4_000)));

    HoldResult result = holds.place(place("card:1", 4_000));

    assertThat(result.replayed()).isTrue();
    assertThat(store.holds).hasSize(1);
  }

  @Test
  void aCaptureIsReplayedForItsKeyAndRefusedOtherwise() {
    Hold hold = holds.place(place("card:1", 4_000)).hold();
    CaptureResult captured = holds.capture(hold.id(), capture("card:1:capture", 3_500));

    assertThat(captured.hold().status()).isEqualTo(HoldStatus.CAPTURED);
    assertThat(holds.capture(hold.id(), capture("card:1:capture", 3_500)).replayed()).isTrue();
    assertThatThrownBy(() -> holds.capture(hold.id(), capture("card:1:capture", 3_000)))
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused");
    assertThatThrownBy(() -> holds.capture(hold.id(), capture("card:1:other", 3_500)))
        .hasFieldOrPropertyWithValue("code", "hold_not_active");
    assertThatThrownBy(() -> holds.release(hold.id()))
        .hasFieldOrPropertyWithValue("code", "hold_not_active");
  }

  @Test
  void aCaptureThatLostTheRaceToARelease() {
    Hold hold = holds.place(place("card:1", 4_000)).hold();
    ledger.whileLocking(() -> store.resolve(hold.id(), HoldStatus.RELEASED, null));

    assertThatThrownBy(() -> holds.capture(hold.id(), capture("card:1:capture", 3_500)))
        .hasFieldOrPropertyWithValue("code", "hold_not_active");
  }

  @Test
  void aCaptureNeedsItsCounterpartyAndAnUnusedKey() {
    Hold hold = holds.place(place("card:1", 4_000)).hold();

    assertThatThrownBy(() ->
            holds.capture(
                hold.id(), new CaptureHold("card:1:capture", Money.of(1, EUR), UUID.randomUUID())))
        .hasFieldOrPropertyWithValue("code", "account_not_found");
    ledger.recordConcurrently(
        dev.alinedbank.ledger.domain.JournalTransaction.draft(
                UUID.randomUUID(), "card:1:capture", "DEPOSIT", NOW, null)
            .debit(clearing, Money.of(1, EUR))
            .credit(ana, Money.of(1, EUR))
            .post());
    assertThatThrownBy(() -> holds.capture(hold.id(), capture("card:1:capture", 3_500)))
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused");
    assertThatThrownBy(() -> holds.capture(UUID.randomUUID(), capture("k", 1)))
        .hasFieldOrPropertyWithValue("code", "hold_not_found");
  }

  @Test
  void releasingEndsAHoldOnceWhoeverDoesIt() {
    Hold first = holds.place(place("card:1", 1_000)).hold();
    Hold second = holds.place(place("card:2", 1_000)).hold();

    assertThat(holds.release(first.id()).status()).isEqualTo(HoldStatus.RELEASED);
    assertThat(holds.release(first.id()).status()).isEqualTo(HoldStatus.RELEASED);
    ledger.whileLocking(() -> store.resolve(second.id(), HoldStatus.EXPIRED, null));
    assertThat(holds.release(second.id()).status()).isEqualTo(HoldStatus.EXPIRED);
  }

  @Test
  void dueHoldsExpireUnlessSomeoneResolvedThemFirst() {
    Hold due = hold("card:1", 1_000, NOW.minusSeconds(60), NOW.minusSeconds(1));
    Hold raced = hold("card:2", 1_000, NOW.minusSeconds(60), NOW.minusSeconds(1));
    store.place(due);
    store.place(raced);
    store.place(hold("card:3", 1_000));
    ledger.whileLocking(() -> store.resolve(raced.id(), HoldStatus.RELEASED, null));

    assertThat(holds.expireDue()).isEqualTo(1);
    assertThat(holds.find(due.id()).status()).isEqualTo(HoldStatus.EXPIRED);
    assertThat(holds.expireDue()).isZero();
  }

  private PlaceHold place(String key, long amount) {
    return new PlaceHold(key, ana.id(), Money.of(amount, EUR), IN_A_WEEK, "auth-1");
  }

  private CaptureHold capture(String key, long amount) {
    return new CaptureHold(key, Money.of(amount, EUR), clearing.id());
  }

  private Hold hold(String key, long amount) {
    return hold(key, amount, NOW, IN_A_WEEK);
  }

  private Hold hold(String key, long amount, Instant placedAt, Instant expiresAt) {
    return new Hold(
        UUID.randomUUID(),
        key,
        ana.id(),
        Money.of(amount, EUR),
        "auth-1",
        placedAt,
        expiresAt,
        HoldStatus.ACTIVE,
        null);
  }
}
