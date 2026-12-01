package dev.alinedbank.account;

import static java.util.Objects.requireNonNull;

import dev.alinedbank.account.ledger.Ledger;
import dev.alinedbank.account.ledger.LedgerBalance;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ledger as account-service sees it, in memory: opening is idempotent by owner, balances are
 * whatever a test sets, and it can be made unavailable.
 */
public class FakeLedger implements Ledger {

  private final Map<UUID, UUID> accountsByOwner = new ConcurrentHashMap<>();
  private final Map<UUID, Currency> currencies = new ConcurrentHashMap<>();
  private final Map<UUID, LedgerBalance> balances = new ConcurrentHashMap<>();
  private final List<UUID> openings = Collections.synchronizedList(new ArrayList<>());
  private volatile boolean down;

  @Override
  public UUID openAccount(UUID ownerRef, Currency currency) {
    failIfDown();
    openings.add(ownerRef);
    return accountsByOwner.computeIfAbsent(
        ownerRef,
        owner -> {
          UUID id = UUID.randomUUID();
          currencies.put(id, currency);
          return id;
        });
  }

  @Override
  public LedgerBalance balance(UUID ledgerAccountId) {
    failIfDown();
    Currency currency = currencies.get(ledgerAccountId);
    if (currency == null) {
      throw new IllegalArgumentException("Unknown ledger account " + ledgerAccountId);
    }
    return balances.getOrDefault(
        ledgerAccountId,
        new LedgerBalance(Money.zero(currency), Money.zero(currency), Money.zero(currency)));
  }

  /** Sets the balance the ledger reports for the account of an owner. */
  void setBalance(UUID ownerRef, long ledgerMinor, long availableMinor, long overdraftMinor) {
    UUID id = requireNonNull(accountsByOwner.get(ownerRef), "no ledger account for " + ownerRef);
    Currency currency = requireNonNull(currencies.get(id));
    balances.put(
        id,
        new LedgerBalance(
            Money.of(ledgerMinor, currency),
            Money.of(availableMinor, currency),
            Money.of(overdraftMinor, currency)));
  }

  /** The owners the ledger was asked to open accounts for, in order, repeats included. */
  List<UUID> openings() {
    return List.copyOf(openings);
  }

  void setDown(boolean down) {
    this.down = down;
  }

  private void failIfDown() {
    if (down) {
      throw new DomainException(
          ErrorCategory.UNAVAILABLE, "ledger_unavailable", "The ledger did not answer");
    }
  }
}
