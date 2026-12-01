package dev.alinedbank.ledger.domain;

import static dev.alinedbank.ledger.domain.Accounts.EUR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A balance is the sum of an account's entries, signed by its normal side. A customer can never
 * spend below zero plus their overdraft; the bank's own accounts have no such limit.
 */
class AccountBalanceTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");

  private final LedgerAccount nostro = Accounts.nostro(EUR);
  private final LedgerAccount ana = Accounts.customer(EUR);
  private final LedgerAccount luis = Accounts.customer(EUR, 5_000);

  @Test
  void theLedgerBalanceIsSignedByTheNormalSide() {
    AccountBalance customer =
        AccountBalance.empty(ana).apply(Side.CREDIT, 10_000).apply(Side.DEBIT, 2_500);
    AccountBalance asset =
        AccountBalance.empty(nostro).apply(Side.DEBIT, 10_000).apply(Side.CREDIT, 2_500);

    assertThat(customer.ledgerBalance()).isEqualTo(Money.of(7_500, EUR));
    assertThat(asset.ledgerBalance()).isEqualTo(Money.of(7_500, EUR));
    assertThat(customer.postedDebitsMinor()).isEqualTo(2_500);
    assertThat(customer.postedCreditsMinor()).isEqualTo(10_000);
  }

  @Test
  void theAvailableBalanceSubtractsHoldsAndAddsTheOverdraft() {
    AccountBalance balance = AccountBalance.empty(luis).apply(Side.CREDIT, 10_000).hold(3_000);

    assertThat(balance.heldMinor()).isEqualTo(3_000);
    assertThat(balance.available()).isEqualTo(Money.of(12_000, EUR));
    assertThat(balance.release(3_000).available()).isEqualTo(Money.of(15_000, EUR));
  }

  @Test
  void postingsApplyEveryEntryAndRefuseToOverdrawACustomer() {
    Map<UUID, AccountBalance> balances =
        Map.of(nostro.id(), AccountBalance.empty(nostro), ana.id(), AccountBalance.empty(ana));
    JournalTransaction deposit =
        JournalTransaction.draft(UUID.randomUUID(), "d", "DEPOSIT", NOW, null)
            .debit(nostro, Money.of(10_000, EUR))
            .credit(ana, Money.of(10_000, EUR))
            .post();
    JournalTransaction tooMuch =
        JournalTransaction.draft(UUID.randomUUID(), "w", "INTERNAL_TRANSFER", NOW, null)
            .debit(ana, Money.of(10_001, EUR))
            .credit(nostro, Money.of(10_001, EUR))
            .post();

    Map<UUID, AccountBalance> after = Postings.apply(balances, deposit);

    assertThat(after.get(ana.id()).ledgerBalance()).isEqualTo(Money.of(10_000, EUR));
    assertThat(after.get(nostro.id()).ledgerBalance()).isEqualTo(Money.of(10_000, EUR));
    assertThatThrownBy(() -> Postings.apply(after, tooMuch))
        .hasFieldOrPropertyWithValue("code", "insufficient_funds");
  }

  @Test
  void theBanksOwnAccountsMayGoBelowZero() {
    Map<UUID, AccountBalance> balances =
        Map.of(nostro.id(), AccountBalance.empty(nostro), ana.id(), AccountBalance.empty(ana));
    JournalTransaction payout =
        JournalTransaction.draft(UUID.randomUUID(), "p", "DEPOSIT", NOW, null)
            .debit(nostro, Money.of(1_000, EUR))
            .credit(ana, Money.of(1_000, EUR))
            .post()
            .reverse(UUID.randomUUID(), "p:reverse", NOW);

    assertThat(
            Postings.apply(
                    Map.of(
                        nostro.id(),
                        AccountBalance.empty(nostro),
                        ana.id(),
                        AccountBalance.empty(ana).apply(Side.CREDIT, 1_000)),
                    payout)
                .get(nostro.id())
                .ledgerBalance())
        .isEqualTo(Money.of(-1_000, EUR));
  }

  @Test
  void postingsRefuseAccountsThatAreNotOpenOrNotLoaded() {
    LedgerAccount blocked = Accounts.blocked(ana);
    JournalTransaction deposit =
        JournalTransaction.draft(UUID.randomUUID(), "d", "DEPOSIT", NOW, null)
            .debit(nostro, Money.of(100, EUR))
            .credit(ana, Money.of(100, EUR))
            .post();

    assertThatThrownBy(() ->
            Postings.apply(
                Map.of(
                    nostro.id(),
                    AccountBalance.empty(nostro),
                    ana.id(),
                    AccountBalance.empty(blocked)),
                deposit))
        .hasFieldOrPropertyWithValue("code", "account_not_open");
    assertThatThrownBy(
            () -> Postings.apply(Map.of(nostro.id(), AccountBalance.empty(nostro)), deposit))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void heldAmountsCannotBeNegative() {
    assertThatThrownBy(() -> AccountBalance.empty(ana).release(1))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
