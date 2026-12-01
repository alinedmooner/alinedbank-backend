package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.creditBalance;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static dev.alinedbank.ledger.LedgerFixtures.drift;
import static dev.alinedbank.ledger.LedgerFixtures.number;
import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.application.Posting.PostingResult;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.money.Money;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Postings under concurrency: accounts are locked in a fixed order, so concurrent debits never
 * overdraw a customer. Concurrent requests with one key record one transaction, and transfers in
 * opposite directions do not deadlock.
 */
@SpringBootTest(properties = "ledger.persistence.lock-timeout=20s")
class PostingConcurrencyIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Autowired Posting posting;

  @Test
  void twoHundredDebitsOfOneOnABalanceOfOneHundredLeaveItAtZero() throws Exception {
    UUID ana = customer().id();
    posting.post(move("fund:" + ana, EUR_NOSTRO, ana, 100));
    List<String> outcomes = new ArrayList<>();

    try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<String>> results = new ArrayList<>();
      for (int i = 0; i < 200; i++) {
        String key = "card:" + ana + ":" + i;
        results.add(threads.submit(() -> outcome(move(key, ana, EUR_CLEARING, 1))));
      }
      for (Future<String> result : results) {
        outcomes.add(result.get());
      }
    }

    assertThat(outcomes.stream().filter("posted"::equals)).hasSize(100);
    assertThat(outcomes.stream().filter("insufficient_funds"::equals)).hasSize(100);
    assertThat(creditBalance(ana)).isZero();
    assertThat(drift()).isZero();
  }

  @Test
  void fiftyConcurrentRequestsWithOneKeyRecordOneTransaction() throws Exception {
    UUID ana = customer().id();
    String key = "rail:sepa:" + UUID.randomUUID();
    Set<UUID> ids = ConcurrentHashMap.newKeySet();
    List<PostingResult> results = new ArrayList<>();

    try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<PostingResult>> futures = new ArrayList<>();
      for (int i = 0; i < 50; i++) {
        futures.add(threads.submit(() -> posting.post(move(key, EUR_NOSTRO, ana, 7))));
      }
      for (Future<PostingResult> future : futures) {
        results.add(future.get());
      }
    }
    results.forEach(result -> ids.add(result.transaction().id()));

    assertThat(ids).hasSize(1);
    assertThat(results.stream().filter(result -> !result.replayed())).hasSize(1);
    assertThat(
            number(
                "SELECT count(*) FROM journal_transaction WHERE idempotency_key = '" + key + "'"))
        .isEqualTo(1);
    assertThat(creditBalance(ana)).isEqualTo(7);
  }

  @Test
  void transfersInOppositeDirectionsDoNotDeadlock() throws Exception {
    UUID ana = customer().id();
    UUID luis = customer().id();
    posting.post(move("fund:" + ana, EUR_NOSTRO, ana, 1_000));
    posting.post(move("fund:" + luis, EUR_NOSTRO, luis, 1_000));
    List<String> outcomes = new ArrayList<>();

    try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<String>> results = new ArrayList<>();
      for (int i = 0; i < 100; i++) {
        String there = "p2p:" + ana + ":" + i;
        String back = "p2p:" + luis + ":" + i;
        results.add(threads.submit(() -> outcome(move(there, ana, luis, 3))));
        results.add(threads.submit(() -> outcome(move(back, luis, ana, 3))));
      }
      for (Future<String> result : results) {
        outcomes.add(result.get());
      }
    }

    assertThat(outcomes).hasSize(200).containsOnly("posted");
    assertThat(creditBalance(ana)).isEqualTo(1_000);
    assertThat(creditBalance(luis)).isEqualTo(1_000);
    assertThat(drift()).isZero();
  }

  private String outcome(PostingRequest request) {
    try {
      posting.post(request);
      return "posted";
    } catch (DomainException refused) {
      return refused.code();
    }
  }

  private static PostingRequest move(String key, UUID from, UUID to, long amountMinor) {
    return new PostingRequest(
        key,
        "INTERNAL_TRANSFER",
        null,
        List.of(
            new Leg(from, Side.DEBIT, Money.of(amountMinor, EUR)),
            new Leg(to, Side.CREDIT, Money.of(amountMinor, EUR))));
  }
}
