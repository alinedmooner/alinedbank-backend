package dev.alinedbank.ledger.domain;

import static dev.alinedbank.ledger.domain.Accounts.EUR;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * The ledger's invariants hold for any sequence of operations: deposits, transfers between
 * customers (some of which must be refused) and reversals of earlier transactions.
 */
class LedgerPropertiesTest {

  private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");

  /** One operation: what kind, between which customers (by index), for how much. */
  record Operation(int kind, int from, int to, long amount) {}

  @Property(tries = 300)
  void theBookAlwaysBalancesAndNoCustomerIsOverdrawn(
      @ForAll("operations") @Size(min = 1, max = 60) List<Operation> operations) {
    LedgerAccount nostro = Accounts.nostro(EUR);
    List<LedgerAccount> customers =
        List.of(Accounts.customer(EUR), Accounts.customer(EUR, 2_000), Accounts.customer(EUR));
    Map<UUID, AccountBalance> balances = new HashMap<>();
    balances.put(nostro.id(), AccountBalance.empty(nostro));
    customers.forEach(customer -> balances.put(customer.id(), AccountBalance.empty(customer)));
    List<JournalTransaction> posted = new ArrayList<>();

    for (Operation operation : operations) {
      JournalTransaction transaction = transactionFor(operation, nostro, customers, posted);
      if (transaction == null) {
        continue;
      }
      try {
        balances.putAll(Postings.apply(balances, transaction));
        posted.add(transaction);
      } catch (DomainException refused) {
        assertThat(refused.code()).isEqualTo("insufficient_funds");
      }

      // Every transaction balances, so the whole book does.
      long debits = 0;
      long credits = 0;
      for (JournalTransaction done : posted) {
        for (Entry entry : done.entries()) {
          if (entry.side() == Side.DEBIT) {
            debits += entry.amount().amountMinor();
          } else {
            credits += entry.amount().amountMinor();
          }
        }
      }
      assertThat(debits).isEqualTo(credits);

      // Each balance is the fold of its account's entries.
      for (AccountBalance balance : balances.values()) {
        long folded = 0;
        for (JournalTransaction done : posted) {
          for (Entry entry : done.entries()) {
            if (entry.accountId().equals(balance.account().id())) {
              folded +=
                  balance.account().accountClass().increasesWith(entry.side())
                      ? entry.amount().amountMinor()
                      : -entry.amount().amountMinor();
            }
          }
        }
        assertThat(balance.ledgerBalance()).isEqualTo(Money.of(folded, EUR));
      }

      // No customer below zero plus their overdraft.
      for (LedgerAccount customer : customers) {
        assertThat(requireNonNull(balances.get(customer.id())).available().isNegative()).isFalse();
      }
    }
  }

  @Property(tries = 200)
  void reversingATransactionRestoresEveryBalance(
      @ForAll("amounts") long deposit, @ForAll("amounts") long transfer) {
    LedgerAccount nostro = Accounts.nostro(EUR);
    LedgerAccount ana = Accounts.customer(EUR);
    LedgerAccount luis = Accounts.customer(EUR);
    Map<UUID, AccountBalance> start =
        Postings.apply(
            Map.of(
                nostro.id(), AccountBalance.empty(nostro),
                ana.id(), AccountBalance.empty(ana),
                luis.id(), AccountBalance.empty(luis)),
            JournalTransaction.draft(UUID.randomUUID(), "d", "DEPOSIT", NOW, null)
                .debit(nostro, Money.of(deposit + transfer, EUR))
                .credit(ana, Money.of(deposit + transfer, EUR))
                .post());
    JournalTransaction move =
        JournalTransaction.draft(UUID.randomUUID(), "t", "INTERNAL_TRANSFER", NOW, null)
            .debit(ana, Money.of(transfer, EUR))
            .credit(luis, Money.of(transfer, EUR))
            .post();

    Map<UUID, AccountBalance> moved = Postings.apply(start, move);
    Map<UUID, AccountBalance> restored =
        Postings.apply(moved, move.reverse(UUID.randomUUID(), "t:reverse", NOW));

    for (UUID account : start.keySet()) {
      assertThat(requireNonNull(restored.get(account)).ledgerBalance())
          .isEqualTo(requireNonNull(start.get(account)).ledgerBalance());
    }
  }

  @Provide
  Arbitrary<List<Operation>> operations() {
    return Combinators.combine(
            Arbitraries.integers().between(0, 2),
            Arbitraries.integers().between(0, 2),
            Arbitraries.integers().between(0, 2),
            Arbitraries.longs().between(1, 50_000))
        .as(Operation::new)
        .list();
  }

  @Provide
  Arbitrary<Long> amounts() {
    return Arbitraries.longs().between(1, 1_000_000_000L);
  }

  /**
   * Builds the transaction of an operation: 0 deposits into a customer, 1 transfers between two
   * customers, 2 reverses an earlier transaction that is not itself a reversal.
   */
  private static @Nullable JournalTransaction transactionFor(
      Operation operation,
      LedgerAccount nostro,
      List<LedgerAccount> customers,
      List<JournalTransaction> posted) {
    LedgerAccount from = customers.get(operation.from());
    LedgerAccount to = customers.get(operation.to());
    Money amount = Money.of(operation.amount(), EUR);
    UUID id = UUID.randomUUID();
    return switch (operation.kind()) {
      case 0 ->
          JournalTransaction.draft(id, id.toString(), "DEPOSIT", NOW, null)
              .debit(nostro, amount)
              .credit(to, amount)
              .post();
      case 1 ->
          from.equals(to)
              ? null
              : JournalTransaction.draft(id, id.toString(), "INTERNAL_TRANSFER", NOW, null)
                  .debit(from, amount)
                  .credit(to, amount)
                  .post();
      default ->
          posted.stream()
              .filter(done -> done.reversesTransactionId() == null)
              .filter(done ->
                  posted.stream().noneMatch(r -> done.id().equals(r.reversesTransactionId())))
              .findFirst()
              .map(done -> done.reverse(id, id.toString(), NOW))
              .orElse(null);
    };
  }
}
