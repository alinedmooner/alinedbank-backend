package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.alinedbank.events.EntryPosted;
import dev.alinedbank.ledger.application.HoldOperations;
import dev.alinedbank.ledger.application.HoldOperations.CaptureHold;
import dev.alinedbank.ledger.application.HoldOperations.PlaceHold;
import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.application.Reversals;
import dev.alinedbank.ledger.domain.LedgerAccount;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import io.confluent.kafka.serializers.KafkaAvroDeserializer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Every entry on a customer's ledger account is published as {@code ledger.entry-posted.v1} through
 * the outbox, in the transaction that records it, keyed by the account so its entries arrive in
 * order, with the balance after its transaction. The bank's own accounts publish nothing, and
 * refused postings publish nothing.
 */
class LedgerEventsIT extends LedgerIntegrationTest {

  private static final String TOPIC = "ledger.entry-posted.v1";

  @Autowired Posting posting;
  @Autowired Reversals reversals;
  @Autowired HoldOperations holds;

  @Test
  void everyCustomerEntryIsPublishedWithTheBalanceAfterItsTransaction() throws SQLException {
    LedgerAccount ana = customer();
    UUID deposit = move("rail:" + UUID.randomUUID(), EUR_NOSTRO, ana.id(), 10_000);
    UUID payment = move("card:" + UUID.randomUUID(), ana.id(), EUR_CLEARING, 2_500);

    List<EntryPosted> events = events(ana.id());

    assertThat(events).hasSize(2);
    EntryPosted credit = events.get(0);
    assertThat(credit.getAccountId()).isEqualTo(ana.id().toString());
    assertThat(credit.getOwnerRef()).isEqualTo(String.valueOf(ana.ownerRef()));
    assertThat(credit.getTransactionId()).isEqualTo(deposit.toString());
    assertThat(credit.getTransactionType()).isEqualTo("INTERNAL_TRANSFER");
    assertThat(credit.getSide()).isEqualTo("CREDIT");
    assertThat(credit.getAmountMinor()).isEqualTo(10_000);
    assertThat(credit.getCurrency()).isEqualTo("EUR");
    assertThat(credit.getLedgerBalanceMinor()).isEqualTo(10_000);
    assertThat(credit.getSchemaVersion()).isEqualTo(1);
    EntryPosted debit = events.get(1);
    assertThat(debit.getTransactionId()).isEqualTo(payment.toString());
    assertThat(debit.getSide()).isEqualTo("DEBIT");
    assertThat(debit.getLedgerBalanceMinor()).isEqualTo(7_500);
    assertThat(events(EUR_NOSTRO)).isEmpty();
  }

  @Test
  void reversalsAndCapturesArePublishedAndRefusalsAreNot() throws SQLException {
    LedgerAccount ana = customer();
    UUID deposit = move("rail:" + UUID.randomUUID(), EUR_NOSTRO, ana.id(), 1_000);
    UUID hold =
        holds
            .place(
                new PlaceHold(
                    "card:" + UUID.randomUUID(),
                    ana.id(),
                    Money.of(400, EUR),
                    Clock.systemUTC().instant().plus(Duration.ofDays(7)),
                    "auth-9"))
            .hold()
            .id();
    holds.capture(
        hold, new CaptureHold("card:" + hold + ":capture", Money.of(300, EUR), EUR_CLEARING));
    assertThatThrownBy(() -> move("card:" + UUID.randomUUID(), ana.id(), EUR_CLEARING, 5_000))
        .hasFieldOrPropertyWithValue("code", "insufficient_funds");
    UUID refund = move("refund:" + UUID.randomUUID(), EUR_CLEARING, ana.id(), 300);
    reversals.reverse(refund, "refund:reverse:" + refund);

    List<EntryPosted> events = events(ana.id());

    assertThat(events)
        .extracting(EntryPosted::getTransactionType, EntryPosted::getLedgerBalanceMinor)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("INTERNAL_TRANSFER", 1_000L),
            org.assertj.core.groups.Tuple.tuple("HOLD_CAPTURE", 700L),
            org.assertj.core.groups.Tuple.tuple("INTERNAL_TRANSFER", 1_000L),
            org.assertj.core.groups.Tuple.tuple("REVERSAL", 700L));
    assertThat(events.get(1).getExternalRef()).isEqualTo("auth-9");
    assertThat(events.get(3).getReversesTransactionId()).isEqualTo(refund.toString());
    assertThat(events.get(0).getTransactionId()).isEqualTo(deposit.toString());
  }

  @Test
  void theEventIdIsTheOutboxRowAndTheKeyIsTheAccount() throws SQLException {
    LedgerAccount ana = customer();
    move("rail:" + UUID.randomUUID(), EUR_NOSTRO, ana.id(), 10);

    try (Connection app = LedgerDatabase.asApp();
        PreparedStatement query =
            app.prepareStatement(
                "SELECT id, topic, message_key, payload FROM outbox WHERE message_key = ?")) {
      query.setString(1, ana.id().toString());
      try (ResultSet row = query.executeQuery()) {
        assertThat(row.next()).isTrue();
        EntryPosted event = decode(row.getBytes("payload"));
        assertThat(row.getString("id")).isEqualTo(event.getEventId());
        assertThat(row.getString("topic")).isEqualTo(TOPIC);
        assertThat(row.next()).isFalse();
      }
    }
  }

  private UUID move(String key, UUID from, UUID to, long amount) {
    return posting
        .post(
            new PostingRequest(
                key,
                "INTERNAL_TRANSFER",
                null,
                List.of(
                    new Leg(from, Side.DEBIT, Money.of(amount, EUR)),
                    new Leg(to, Side.CREDIT, Money.of(amount, EUR)))))
        .transaction()
        .id();
  }

  /** The account's events, in the order they were written. */
  private static List<EntryPosted> events(UUID account) throws SQLException {
    List<EntryPosted> events = new ArrayList<>();
    try (Connection app = LedgerDatabase.asApp();
        PreparedStatement query =
            app.prepareStatement(
                "SELECT payload FROM outbox WHERE topic = ? AND message_key = ? ORDER BY id")) {
      query.setString(1, TOPIC);
      query.setString(2, account.toString());
      try (ResultSet rows = query.executeQuery()) {
        while (rows.next()) {
          events.add(decode(rows.getBytes("payload")));
        }
      }
    }
    return events;
  }

  /** Reads an event as a Kafka consumer would. */
  private static EntryPosted decode(byte[] payload) {
    try (KafkaAvroDeserializer deserializer = new KafkaAvroDeserializer()) {
      deserializer.configure(
          Map.of("schema.registry.url", "mock://" + REGISTRY, "specific.avro.reader", true), false);
      return (EntryPosted) deserializer.deserialize(TOPIC, payload);
    }
  }
}
