package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.ledger.adapter.in.scheduling.LedgerVerificationScheduling;
import dev.alinedbank.ledger.application.HoldOperations;
import dev.alinedbank.ledger.application.HoldOperations.CaptureHold;
import dev.alinedbank.ledger.application.HoldOperations.PlaceHold;
import dev.alinedbank.ledger.application.LedgerVerification;
import dev.alinedbank.ledger.application.LedgerVerification.VerificationReport;
import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.application.Reversals;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.money.Money;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A day of banking, chosen at random but repeatable (fixed seed): deposits, transfers between
 * customers, card holds that are captured or released, and reversals, some of them refused. After
 * it, debits equal credits in every currency, every stored balance agrees with the journal and the
 * holds, and the verification publishes both facts as metrics.
 */
class LedgerVerificationIT extends LedgerIntegrationTest {

  @Autowired Posting posting;
  @Autowired HoldOperations holds;
  @Autowired Reversals reversals;
  @Autowired LedgerVerification verification;
  @Autowired LedgerVerificationScheduling scheduling;
  @Autowired MeterRegistry meters;

  @Test
  void aRandomDayOfBankingLeavesTheBookSound() throws Exception {
    Random random = new Random(20_261_201L);
    List<UUID> customers = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      UUID account = customer().id();
      customers.add(account);
      move("fund:" + account, "DEPOSIT", EUR_NOSTRO, account, 50_000);
    }
    List<UUID> transfers = new ArrayList<>();
    int refused = 0;

    for (int step = 0; step < 300; step++) {
      UUID ana = customers.get(random.nextInt(customers.size()));
      UUID luis = customers.get(random.nextInt(customers.size()));
      long amount = 1L + random.nextInt(20_000);
      try {
        switch (random.nextInt(5)) {
          case 0 -> move("rail:" + step, "DEPOSIT", EUR_NOSTRO, ana, amount);
          case 1 -> {
            if (!ana.equals(luis)) {
              transfers.add(move("p2p:" + step, "INTERNAL_TRANSFER", ana, luis, amount));
            }
          }
          case 2 -> {
            UUID hold =
                holds
                    .place(
                        new PlaceHold(
                            "card:" + step,
                            ana,
                            Money.of(amount, EUR),
                            Clock.systemUTC().instant().plus(Duration.ofDays(7)),
                            null))
                    .hold()
                    .id();
            if (random.nextBoolean()) {
              holds.capture(
                  hold,
                  new CaptureHold(
                      "card:" + step + ":capture",
                      Money.of(1 + random.nextInt((int) amount), EUR),
                      EUR_CLEARING));
            } else {
              holds.release(hold);
            }
          }
          case 3 -> {
            if (!transfers.isEmpty()) {
              UUID transfer = transfers.remove(random.nextInt(transfers.size()));
              reversals.reverse(transfer, "p2p:reverse:" + transfer);
            }
          }
          default -> move("withdrawal:" + step, "INTERNAL_TRANSFER", ana, EUR_CLEARING, amount);
        }
      } catch (DomainException expected) {
        assertThat(expected.code()).isIn("insufficient_funds", "already_reversed");
        refused++;
      }
    }

    VerificationReport report = verification.verify();

    assertThat(refused).as("some operations are refused").isPositive();
    assertThat(report.imbalanceByCurrency())
        .isNotEmpty()
        .allSatisfy((currency, imbalance) -> assertThat(imbalance).isZero());
    assertThat(report.driftingAccounts()).isEmpty();
    assertThat(report.isClean()).isTrue();
  }

  @Test
  void theVerificationIsPublishedAsMetrics() {
    scheduling.verify();

    assertThat(meters.get("ledger.imbalance").tag("currency", "EUR").gauge().value()).isZero();
    assertThat(meters.get("ledger.balance.drift").gauge().value()).isZero();
    assertThat(meters.get("ledger.verification.clean").gauge().value()).isEqualTo(1.0);
  }

  private UUID move(String key, String type, UUID from, UUID to, long amount) {
    return posting
        .post(
            new PostingRequest(
                key + ":" + from,
                type,
                null,
                List.of(
                    new Leg(from, Side.DEBIT, Money.of(amount, EUR)),
                    new Leg(to, Side.CREDIT, Money.of(amount, EUR)))))
        .transaction()
        .id();
  }
}
