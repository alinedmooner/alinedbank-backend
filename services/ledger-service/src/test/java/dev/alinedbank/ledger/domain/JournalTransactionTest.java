package dev.alinedbank.ledger.domain;

import static dev.alinedbank.ledger.domain.Accounts.EUR;
import static dev.alinedbank.ledger.domain.Accounts.MXN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A transaction is a set of entries whose debits equal their credits in every currency. */
class JournalTransactionTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");

  private final LedgerAccount nostro = Accounts.nostro(EUR);
  private final LedgerAccount ana = Accounts.customer(EUR);
  private final LedgerAccount fees = Accounts.fees(EUR);

  @Test
  void aDepositDebitsTheNostroAndCreditsTheCustomer() {
    JournalTransaction deposit =
        draft("rail:sepa:evt-1:deposit")
            .debit(nostro, Money.of(10_000, EUR))
            .credit(ana, Money.of(10_000, EUR))
            .post();

    assertThat(deposit.entries()).hasSize(2);
    assertThat(deposit.entries().get(0))
        .isEqualTo(new Entry(1, nostro.id(), Side.DEBIT, Money.of(10_000, EUR)));
    assertThat(deposit.entries().get(1))
        .isEqualTo(new Entry(2, ana.id(), Side.CREDIT, Money.of(10_000, EUR)));
    assertThat(deposit.type()).isEqualTo("DEPOSIT");
    assertThat(deposit.idempotencyKey()).isEqualTo("rail:sepa:evt-1:deposit");
    assertThat(deposit.reversesTransactionId()).isNull();
  }

  @Test
  void aTransactionMayHaveMoreThanTwoEntries() {
    JournalTransaction withFee =
        draft("payment:p-1:capture")
            .debit(ana, Money.of(10_150, EUR))
            .credit(nostro, Money.of(10_000, EUR))
            .credit(fees, Money.of(150, EUR))
            .post();

    assertThat(withFee.entries()).extracting(Entry::lineNumber).containsExactly(1, 2, 3);
  }

  @Test
  void refusesATransactionWhoseDebitsAndCreditsDiffer() {
    assertThatThrownBy(() ->
            draft("k")
                .debit(nostro, Money.of(10_000, EUR))
                .credit(ana, Money.of(9_999, EUR))
                .post())
        .isInstanceOf(DomainException.class)
        .hasFieldOrPropertyWithValue("code", "unbalanced_transaction");
  }

  @Test
  void balancesEachCurrencyOnItsOwn() {
    LedgerAccount mxnNostro = Accounts.nostro(MXN);
    LedgerAccount luis = Accounts.customer(MXN);

    JournalTransaction twoCurrencies =
        draft("fx:1")
            .debit(nostro, Money.of(100, EUR))
            .credit(ana, Money.of(100, EUR))
            .debit(mxnNostro, Money.of(2_000, MXN))
            .credit(luis, Money.of(2_000, MXN))
            .post();
    assertThat(twoCurrencies.entries()).hasSize(4);

    assertThatThrownBy(() ->
            draft("fx:2").debit(nostro, Money.of(100, EUR)).credit(luis, Money.of(100, MXN)).post())
        .hasFieldOrPropertyWithValue("code", "unbalanced_transaction");
  }

  @Test
  void refusesTransactionsThatAreNotProperPostings() {
    assertThatThrownBy(() -> draft("k").debit(nostro, Money.of(1, EUR)).post())
        .hasFieldOrPropertyWithValue("code", "unbalanced_transaction");
    assertThatThrownBy(() -> draft("k").post())
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() -> draft("k").debit(nostro, Money.of(0, EUR)))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() -> draft("k").credit(ana, Money.of(-5, EUR)))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() -> draft("k").credit(ana, Money.of(5, MXN)))
        .hasFieldOrPropertyWithValue("code", "invalid_posting");
    assertThatThrownBy(() -> JournalTransaction.draft(UUID.randomUUID(), " ", "DEPOSIT", NOW, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aReversalIsTheExactMirrorOfTheOriginal() {
    JournalTransaction original =
        draft("payment:p-1:capture")
            .debit(ana, Money.of(10_150, EUR))
            .credit(nostro, Money.of(10_000, EUR))
            .credit(fees, Money.of(150, EUR))
            .post();

    JournalTransaction reversal =
        original.reverse(UUID.randomUUID(), "payment:p-1:reverse", NOW.plusSeconds(60));

    assertThat(reversal.type()).isEqualTo("REVERSAL");
    assertThat(reversal.reversesTransactionId()).isEqualTo(original.id());
    assertThat(reversal.entries())
        .extracting(Entry::accountId, Entry::side, Entry::amount)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(ana.id(), Side.CREDIT, Money.of(10_150, EUR)),
            org.assertj.core.groups.Tuple.tuple(nostro.id(), Side.DEBIT, Money.of(10_000, EUR)),
            org.assertj.core.groups.Tuple.tuple(fees.id(), Side.DEBIT, Money.of(150, EUR)));
    assertThatThrownBy(() -> reversal.reverse(UUID.randomUUID(), "again", NOW))
        .hasFieldOrPropertyWithValue("code", "reversal_of_reversal");
  }

  @Test
  void aRetryWithTheSameMovementIsRecognisedWhateverItsIdAndTime() {
    JournalTransaction first =
        draft("k").debit(nostro, Money.of(100, EUR)).credit(ana, Money.of(100, EUR)).post();
    JournalTransaction retried =
        JournalTransaction.draft(UUID.randomUUID(), "k", "DEPOSIT", NOW.plusSeconds(5), null)
            .debit(nostro, Money.of(100, EUR))
            .credit(ana, Money.of(100, EUR))
            .post();
    JournalTransaction otherAmount =
        draft("k").debit(nostro, Money.of(101, EUR)).credit(ana, Money.of(101, EUR)).post();
    JournalTransaction otherAccount =
        draft("k").debit(nostro, Money.of(100, EUR)).credit(fees, Money.of(100, EUR)).post();
    JournalTransaction otherType =
        JournalTransaction.draft(UUID.randomUUID(), "k", "ADJUSTMENT", NOW, null)
            .debit(nostro, Money.of(100, EUR))
            .credit(ana, Money.of(100, EUR))
            .post();
    JournalTransaction otherReference =
        JournalTransaction.draft(UUID.randomUUID(), "k", "DEPOSIT", NOW, "sepa-1")
            .debit(nostro, Money.of(100, EUR))
            .credit(ana, Money.of(100, EUR))
            .post();

    assertThat(first.sameMovementAs(retried)).isTrue();
    assertThat(first.sameMovementAs(otherAmount)).isFalse();
    assertThat(first.sameMovementAs(otherAccount)).isFalse();
    assertThat(first.sameMovementAs(otherType)).isFalse();
    assertThat(first.sameMovementAs(otherReference)).isFalse();
  }

  private TransactionDraft draft(String idempotencyKey) {
    return JournalTransaction.draft(UUID.randomUUID(), idempotencyKey, "DEPOSIT", NOW, null);
  }
}
