package dev.alinedbank.ledger.adapter.out.messaging;

import dev.alinedbank.events.EntryPosted;
import dev.alinedbank.ledger.application.LedgerEvents;
import dev.alinedbank.ledger.application.TimeOrderedIds;
import dev.alinedbank.ledger.domain.AccountBalance;
import dev.alinedbank.ledger.domain.Entry;
import dev.alinedbank.ledger.domain.JournalTransaction;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.platform.outbox.Outbox;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Publishes {@code ledger.entry-posted.v1} through the outbox: one event per entry on a customer
 * account, keyed by the account. Entries on the bank's own accounts are not published: nothing
 * outside the ledger needs them, and one of them (a nostro) is in almost every transaction, which
 * would make its partition the hottest of all.
 */
@Component
class OutboxLedgerEvents implements LedgerEvents {

  /** Where events are written, in the caller's transaction. */
  private final Outbox outbox;

  /** The source of event identifiers. */
  private final TimeOrderedIds ids;

  /** The source of the recording instant. */
  private final Clock clock;

  /**
   * Creates the publisher.
   *
   * @param outbox where events are written
   * @param ids the source of event identifiers
   * @param clock the source of the recording instant
   */
  OutboxLedgerEvents(Outbox outbox, TimeOrderedIds ids, Clock clock) {
    this.outbox = outbox;
    this.ids = ids;
    this.clock = clock;
  }

  @Override
  public void entriesPosted(
      JournalTransaction transaction, Map<UUID, AccountBalance> balancesAfter) {
    Instant recordedAt = clock.instant();
    for (Entry entry : transaction.entries()) {
      AccountBalance balance = balancesAfter.get(entry.accountId());
      if (balance == null || balance.account().ownerRef() == null) {
        continue;
      }
      LedgerAccount account = balance.account();
      EntryPosted event =
          EntryPosted.newBuilder()
              .setEventId(ids.next().toString())
              .setOccurredAt(recordedAt)
              .setSchemaVersion(1)
              .setAccountId(account.id().toString())
              .setOwnerRef(String.valueOf(account.ownerRef()))
              .setTransactionId(transaction.id().toString())
              .setLineNumber(entry.lineNumber())
              .setTransactionType(transaction.type())
              .setEffectiveAt(transaction.effectiveAt())
              .setExternalRef(transaction.externalRef())
              .setReversesTransactionId(Objects.toString(transaction.reversesTransactionId(), null))
              .setSide(entry.side().name())
              .setAmountMinor(entry.amount().amountMinor())
              .setCurrency(entry.amount().currency().getCurrencyCode())
              .setLedgerBalanceMinor(balance.ledgerBalance().amountMinor())
              .build();
      outbox.publish(LedgerTopics.ENTRY_POSTED, account.id().toString(), event);
    }
  }
}
