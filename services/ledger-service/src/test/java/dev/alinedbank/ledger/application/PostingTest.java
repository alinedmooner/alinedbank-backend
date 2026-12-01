package dev.alinedbank.ledger.application;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.application.Posting.PostingResult;
import dev.alinedbank.ledger.domain.AccountClass;
import dev.alinedbank.ledger.domain.AccountStatus;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Posting a transaction: a key derived from its cause records it once. A retry of the same movement
 * gets the first transaction back, and another movement under the same key is refused. Unknown
 * accounts and types are refused, and nothing is recorded when a rule fails.
 */
class PostingTest {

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
  private final Posting posting =
      new Posting(
          ledger,
          ledger,
          Set.of("DEPOSIT", "INTERNAL_TRANSFER", "ADJUSTMENT", "REVERSAL", "HOLD_CAPTURE")
              ::contains,
          Clock.fixed(NOW, ZoneOffset.UTC),
          new TimeOrderedIds(Clock.fixed(NOW, ZoneOffset.UTC)),
          (transaction, balancesAfter) -> {});

  @BeforeEach
  void openAccounts() {
    ledger.open(nostro);
    ledger.open(ana);
  }

  @Test
  void postsABalancedTransactionEffectiveNow() {
    PostingResult result = posting.post(deposit("rail:sepa:1", 10_000));

    assertThat(result.replayed()).isFalse();
    JournalTransaction recorded = result.transaction();
    assertThat(recorded.type()).isEqualTo("DEPOSIT");
    assertThat(recorded.effectiveAt()).isEqualTo(NOW);
    assertThat(recorded.externalRef()).isEqualTo("sepa-1");
    assertThat(recorded.entries()).hasSize(2);
    assertThat(ledger.findByIdempotencyKey("rail:sepa:1")).contains(recorded);
    assertThat(requireNonNull(ledger.balances.get(ana.id())).ledgerBalance())
        .isEqualTo(Money.of(10_000, EUR));
  }

  @Test
  void aRetryOfTheSameMovementGetsTheFirstTransaction() {
    JournalTransaction first = posting.post(deposit("rail:sepa:1", 10_000)).transaction();

    PostingResult retry = posting.post(deposit("rail:sepa:1", 10_000));

    assertThat(retry.replayed()).isTrue();
    assertThat(retry.transaction()).isEqualTo(first);
    assertThat(ledger.byKey).hasSize(1);
    assertThat(requireNonNull(ledger.balances.get(ana.id())).ledgerBalance())
        .isEqualTo(Money.of(10_000, EUR));
  }

  @Test
  void anotherMovementUnderAUsedKeyIsRefused() {
    posting.post(deposit("rail:sepa:1", 10_000));

    assertThatThrownBy(() -> posting.post(deposit("rail:sepa:1", 10_001)))
        .isInstanceOf(DomainException.class)
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused")
        .hasFieldOrPropertyWithValue("category", ErrorCategory.CONFLICT);
  }

  @Test
  void aConcurrentRequestWithTheSameKeyDecidesTheAnswer() {
    JournalTransaction theirs =
        JournalTransaction.draft(UUID.randomUUID(), "rail:sepa:1", "DEPOSIT", NOW, "sepa-1")
            .debit(nostro, Money.of(10_000, EUR))
            .credit(ana, Money.of(10_000, EUR))
            .post();
    ledger.recordConcurrently(theirs);

    PostingResult result = posting.post(deposit("rail:sepa:1", 10_000));

    assertThat(result.replayed()).isTrue();
    assertThat(result.transaction()).isEqualTo(theirs);

    ledger.recordConcurrently(
        JournalTransaction.draft(UUID.randomUUID(), "rail:sepa:2", "DEPOSIT", NOW, "sepa-1")
            .debit(nostro, Money.of(1, EUR))
            .credit(ana, Money.of(1, EUR))
            .post());
    assertThatThrownBy(() -> posting.post(deposit("rail:sepa:2", 10_000)))
        .hasFieldOrPropertyWithValue("code", "idempotency_key_reused");
  }

  @Test
  void refusesUnknownAccountsUnknownTypesAndTypesWithTheirOwnOperation() {
    assertThatThrownBy(() ->
            posting.post(
                new PostingRequest(
                    "k",
                    "DEPOSIT",
                    null,
                    List.of(
                        new Leg(nostro.id(), Side.DEBIT, Money.of(1, EUR)),
                        new Leg(UUID.randomUUID(), Side.CREDIT, Money.of(1, EUR))))))
        .hasFieldOrPropertyWithValue("code", "account_not_found");
    assertThatThrownBy(() ->
            posting.post(
                new PostingRequest(
                    "k",
                    "GIFT",
                    null,
                    List.of(
                        new Leg(nostro.id(), Side.DEBIT, Money.of(1, EUR)),
                        new Leg(ana.id(), Side.CREDIT, Money.of(1, EUR))))))
        .hasFieldOrPropertyWithValue("code", "unknown_transaction_type");
    assertThatThrownBy(() ->
            posting.post(
                new PostingRequest(
                    "k",
                    "REVERSAL",
                    null,
                    List.of(
                        new Leg(nostro.id(), Side.DEBIT, Money.of(1, EUR)),
                        new Leg(ana.id(), Side.CREDIT, Money.of(1, EUR))))))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() ->
            posting.post(
                new PostingRequest(
                    "k",
                    "HOLD_CAPTURE",
                    null,
                    List.of(
                        new Leg(ana.id(), Side.DEBIT, Money.of(1, EUR)),
                        new Leg(nostro.id(), Side.CREDIT, Money.of(1, EUR))))))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThat(ledger.byKey).isEmpty();
  }

  @Test
  void recordsNothingWhenARuleFails() {
    assertThatThrownBy(() ->
            posting.post(
                new PostingRequest(
                    "withdrawal:1",
                    "INTERNAL_TRANSFER",
                    null,
                    List.of(
                        new Leg(ana.id(), Side.DEBIT, Money.of(1, EUR)),
                        new Leg(nostro.id(), Side.CREDIT, Money.of(1, EUR))))))
        .hasFieldOrPropertyWithValue("code", "insufficient_funds");
    assertThat(ledger.byKey).isEmpty();
  }

  private PostingRequest deposit(String key, long amountMinor) {
    return new PostingRequest(
        key,
        "DEPOSIT",
        "sepa-1",
        List.of(
            new Leg(nostro.id(), Side.DEBIT, Money.of(amountMinor, EUR)),
            new Leg(ana.id(), Side.CREDIT, Money.of(amountMinor, EUR))));
  }
}
