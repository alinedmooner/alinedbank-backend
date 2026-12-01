package dev.alinedbank.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.ledger.application.Posting.PostingResult;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Reversals on an in-memory ledger, with the races decided on purpose: a retry gets the first
 * reversal, another key gets {@code already_reversed}, also when a concurrent request reverses the
 * transaction while this one waits for its locks, and a key used by another transaction is refused.
 */
class ReversalsTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");
  private static final Currency EUR = Currency.getInstance("EUR");

  private final LedgerAccount nostro =
      new LedgerAccount(
          UUID.randomUUID(),
          "EUR.NOSTRO",
          "NOSTRO",
          AccountClass.ASSET,
          EUR,
          null,
          0,
          AccountStatus.OPEN);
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

  private final InMemoryLedger ledger = new InMemoryLedger();
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final Reversals reversals =
      new Reversals(ledger, ledger, clock, new TimeOrderedIds(clock), (t, b) -> {});
  private JournalTransaction deposit;

  @BeforeEach
  void deposit() {
    ledger.open(nostro);
    ledger.open(ana);
    deposit =
        JournalTransaction.draft(UUID.randomUUID(), "rail:1", "DEPOSIT", NOW, null)
            .debit(nostro, Money.of(1_000, EUR))
            .credit(ana, Money.of(1_000, EUR))
            .post();
    ledger.record(deposit);
  }

  @Test
  void aTransactionIsReversedOnce() {
    PostingResult first = reversals.reverse(deposit.id(), "rail:1:reverse");

    assertThat(first.replayed()).isFalse();
    assertThat(reversals.reverse(deposit.id(), "rail:1:reverse").replayed()).isTrue();
    assertThatThrownBy(() -> reversals.reverse(deposit.id(), "another"))
        .hasFieldOrPropertyWithValue("code", "already_reversed");
    assertThatThrownBy(() -> reversals.reverse(deposit.id(), "rail:1"))
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused");
    assertThatThrownBy(() -> reversals.reverse(UUID.randomUUID(), "x"))
        .hasFieldOrPropertyWithValue("code", "transaction_not_found");
  }

  @Test
  void aConcurrentReversalWinsTheRace() {
    ledger.whileLocking(() -> ledger.record(deposit.reverse(UUID.randomUUID(), "theirs", NOW)));

    assertThatThrownBy(() -> reversals.reverse(deposit.id(), "mine"))
        .hasFieldOrPropertyWithValue("code", "already_reversed");
  }

  @Test
  void aKeyTakenByAnotherTransactionAtTheLastMomentIsRefused() {
    ledger.recordConcurrently(
        JournalTransaction.draft(UUID.randomUUID(), "rail:1:reverse", "DEPOSIT", NOW, null)
            .debit(nostro, Money.of(1, EUR))
            .credit(ana, Money.of(1, EUR))
            .post());

    assertThatThrownBy(() -> reversals.reverse(deposit.id(), "rail:1:reverse"))
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused");
  }
}
