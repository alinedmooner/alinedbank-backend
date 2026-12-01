package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static dev.alinedbank.ledger.LedgerFixtures.creditBalance;
import static dev.alinedbank.ledger.LedgerFixtures.customer;
import static dev.alinedbank.ledger.LedgerFixtures.drift;
import static dev.alinedbank.ledger.LedgerFixtures.execute;
import static dev.alinedbank.ledger.LedgerFixtures.held;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import dev.alinedbank.ledger.application.HoldOperations;
import dev.alinedbank.ledger.application.HoldOperations.CaptureHold;
import dev.alinedbank.ledger.application.HoldOperations.PlaceHold;
import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.money.Money;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Holds over the internal API. A hold is placed against the available balance, captured for at most
 * its amount (the rest is given back), released or expired, each exactly once. Under concurrency,
 * holds never exceed the available balance, and a capture racing a release leaves one winner.
 */
@SpringBootTest(properties = "ledger.persistence.lock-timeout=20s")
@AutoConfigureMockMvc
class HoldIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Autowired MockMvcTester mvc;
  @Autowired Posting posting;
  @Autowired HoldOperations holds;

  /** One expiry per test, so a repeated placement is the same placement. */
  private final Instant expiry = inAWeek();

  @Test
  void placesCapturesAndReadsAHold() throws SQLException {
    UUID ana = funded(10_000);
    String key = "card:" + UUID.randomUUID() + ":hold";

    MvcTestResult placed = postHold(key, ana, 4_000);

    assertThat(placed).hasStatus(201);
    String holdId = idFromLocation(placed);
    assertThat(placed).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");
    assertThat(placed).bodyJson().extractingPath("$.amount.amountMinor").isEqualTo(4_000);
    assertThat(held(ana)).isEqualTo(4_000);
    assertThat(postHold(key, ana, 4_000))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.id")
        .isEqualTo(holdId);
    assertThat(postHold(key, ana, 4_001))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("idempotency_key_reused");
    assertThat(postHold("card:" + UUID.randomUUID() + ":hold", ana, 6_001))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("insufficient_funds");

    String captureKey = "card:" + holdId + ":capture";
    MvcTestResult captured = capture(holdId, captureKey, 3_500, EUR_CLEARING);

    assertThat(captured).hasStatus(201);
    assertThat(captured).bodyJson().extractingPath("$.hold.status").isEqualTo("CAPTURED");
    assertThat(captured).bodyJson().extractingPath("$.transaction.type").isEqualTo("HOLD_CAPTURE");
    assertThat(captured)
        .bodyJson()
        .extractingPath("$.hold.captureTransactionId")
        .isEqualTo(
            requireNonNull(captured.getResponse().getHeader("Location")).replaceAll(".*/", ""));
    assertThat(held(ana)).isZero();
    assertThat(creditBalance(ana)).isEqualTo(6_500);
    assertThat(capture(holdId, captureKey, 3_500, EUR_CLEARING)).hasStatusOk();
    assertThat(capture(holdId, "card:other:capture", 3_500, EUR_CLEARING))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("hold_not_active");
    assertThat(release(holdId))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("hold_not_active");
    assertThat(
            mvc.get()
                .uri("/internal/v1/holds/" + holdId)
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("CAPTURED");
    assertThat(drift()).isZero();
  }

  @Test
  void releasingIsIdempotentAndEndsTheHold() throws SQLException {
    UUID ana = funded(1_000);
    String holdId = idFromLocation(postHold("card:" + UUID.randomUUID() + ":hold", ana, 700));

    assertThat(release(holdId))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("RELEASED");
    assertThat(release(holdId))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("RELEASED");

    assertThat(held(ana)).isZero();
    assertThat(capture(holdId, "card:" + holdId + ":capture", 700, EUR_CLEARING))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("hold_not_active");
  }

  @Test
  void refusalsHaveStableCodes() throws SQLException {
    UUID ana = funded(1_000);
    String holdId = idFromLocation(postHold("card:" + UUID.randomUUID() + ":hold", ana, 500));

    assertThat(capture(holdId, "card:" + holdId + ":capture", 501, EUR_CLEARING))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("capture_exceeds_hold");
    assertThat(capture(holdId, "card:" + holdId + ":capture", 100, UUID.randomUUID()))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
    assertThat(release(UUID.randomUUID().toString()))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("hold_not_found");
    assertThat(postHold("card:" + UUID.randomUUID() + ":hold", UUID.randomUUID(), 1))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
    assertThat(
            mvc.post()
                .uri("/internal/v1/holds/" + holdId + "/release")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read"))))
        .hasStatus(403);
    assertThat(held(ana)).isEqualTo(500);
  }

  @Test
  void dueHoldsExpire() throws SQLException {
    UUID ana = funded(1_000);
    UUID due = UUID.randomUUID();
    execute(
        "INSERT INTO account_hold"
            + " (id, idempotency_key, account_id, amount_minor, placed_at, expires_at) VALUES ('"
            + due
            + "', 'hold:"
            + due
            + "', '"
            + ana
            + "', 300, now() - interval '8 days', now() - interval '1 day')");
    assertThat(held(ana)).isEqualTo(300);

    // The schedule of another test context may expire it first; either way it ends expired.
    holds.expireDue();

    assertThat(held(ana)).isZero();
    assertThat(holds.find(due).status().name()).isEqualTo("EXPIRED");
    assertThat(holds.expireDue()).isZero();
  }

  @Test
  void concurrentHoldsNeverExceedTheAvailableBalance() throws Exception {
    UUID ana = funded(100);
    List<String> outcomes = new ArrayList<>();

    try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<String>> results = new ArrayList<>();
      for (int i = 0; i < 30; i++) {
        String key = "card:" + ana + ":" + i;
        results.add(
            threads.submit(() ->
                outcome(() ->
                    holds.place(new PlaceHold(key, ana, Money.of(10, EUR), inAWeek(), null)))));
      }
      for (Future<String> result : results) {
        outcomes.add(result.get());
      }
    }

    assertThat(outcomes.stream().filter("done"::equals)).hasSize(10);
    assertThat(outcomes.stream().filter("insufficient_funds"::equals)).hasSize(20);
    assertThat(held(ana)).isEqualTo(100);
  }

  @Test
  void aCaptureRacingAReleaseHasOneWinner() throws Exception {
    UUID ana = funded(10_000);
    List<UUID> placed = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      placed.add(
          holds
              .place(
                  new PlaceHold("card:" + ana + ":" + i, ana, Money.of(100, EUR), inAWeek(), null))
              .hold()
              .id());
    }
    List<String> outcomes = new ArrayList<>();

    try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<String>> results = new ArrayList<>();
      for (UUID hold : placed) {
        results.add(
            threads.submit(() ->
                outcome(() ->
                    holds.capture(
                        hold,
                        new CaptureHold(
                            "card:" + hold + ":capture", Money.of(100, EUR), EUR_CLEARING)))));
        results.add(threads.submit(() -> outcome(() -> holds.release(hold))));
      }
      for (Future<String> result : results) {
        outcomes.add(result.get());
      }
    }

    assertThat(outcomes.stream().filter("done"::equals)).hasSize(20);
    assertThat(outcomes.stream().filter("hold_not_active"::equals)).hasSize(20);
    assertThat(held(ana)).isZero();
    assertThat(drift()).isZero();
  }

  private static Instant inAWeek() {
    return Clock.systemUTC().instant().plus(Duration.ofDays(7));
  }

  private static String outcome(Runnable operation) {
    try {
      operation.run();
      return "done";
    } catch (DomainException refused) {
      return refused.code();
    }
  }

  private UUID funded(long amount) throws SQLException {
    UUID account = customer().id();
    posting.post(
        new PostingRequest(
            "fund:" + account,
            "DEPOSIT",
            null,
            List.of(
                new Leg(EUR_NOSTRO, Side.DEBIT, Money.of(amount, EUR)),
                new Leg(account, Side.CREDIT, Money.of(amount, EUR)))));
    return account;
  }

  private MvcTestResult postHold(String key, UUID account, long amount) {
    return mvc.post()
        .uri("/internal/v1/holds")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"idempotencyKey": "%s", "accountId": "%s", "externalRef": "auth-1",
             "amount": {"amountMinor": %d, "currency": "EUR"}, "expiresAt": "%s"}
            """
                .formatted(key, account, amount, expiry))
        .exchange();
  }

  private MvcTestResult capture(String holdId, String key, long amount, UUID counterparty) {
    return mvc.post()
        .uri("/internal/v1/holds/" + holdId + "/capture")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"idempotencyKey": "%s", "counterpartyAccountId": "%s",
             "amount": {"amountMinor": %d, "currency": "EUR"}}
            """
                .formatted(key, counterparty, amount))
        .exchange();
  }

  private MvcTestResult release(String holdId) {
    return mvc.post()
        .uri("/internal/v1/holds/" + holdId + "/release")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
        .exchange();
  }

  private static String idFromLocation(MvcTestResult created) {
    return requireNonNull(created.getResponse().getHeader("Location")).replaceAll(".*/", "");
  }
}
