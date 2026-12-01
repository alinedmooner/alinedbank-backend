package dev.alinedbank.platform.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The {@code Idempotency-Key} rules of the front-end's {@code contracts/conventions.md}: one key
 * per user intent, the stored response for a repeat, 409 {@code idempotency_key_reused} for the
 * same key with another payload, keys scoped to the caller.
 */
@SpringBootTest(
    properties = {
      "alinedbank.idempotency.lease=PT2S",
      "alinedbank.idempotency.max-body-size=64",
      "spring.flyway.locations=classpath:db/platform/idempotency",
      "spring.flyway.default-schema=payment",
      "spring.flyway.schemas=payment",
      "spring.flyway.create-schemas=false"
    })
@AutoConfigureMockMvc
class IdempotencyKeyIT {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("payment");
  private static final Principal ANA = () -> "user-ana";
  private static final Principal LUIS = () -> "user-luis";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired IdempotencyPurger purger;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    POSTGRES.start();
    POSTGRES
        .database("payment")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  @BeforeEach
  void resetCounters() {
    IdempotencyTestApplication.TRANSFERS.set(0);
    IdempotencyTestApplication.FAILURES.set(0);
  }

  @Test
  void aRepeatReturnsTheStoredResponseWithoutRunningAgain() {
    String key = UUID.randomUUID().toString();

    MvcTestResult first = transfer(ANA, key, "{\"to\": \"luis\"}");
    MvcTestResult repeat = transfer(ANA, key, "{\"to\": \"luis\"}");

    String location = String.valueOf(first.getResponse().getHeader("Location"));
    assertThat(first).hasStatus(201).doesNotContainHeader("Idempotent-Replayed");
    assertThat(location).startsWith("/test/transfers/");
    assertThat(repeat)
        .hasStatus(201)
        .hasHeader("Idempotent-Replayed", "true")
        .hasHeader("Location", location);
    assertThat(body(repeat)).isEqualTo(body(first));
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(1);
  }

  @Test
  void theSameKeyWithAnotherPayloadIsAConflict() {
    String key = UUID.randomUUID().toString();
    transfer(ANA, key, "{\"to\": \"luis\"}");

    assertThat(transfer(ANA, key, "{\"to\": \"marta\"}"))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("idempotency_key_reused");
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(1);
  }

  @Test
  void keysBelongToTheirCaller() {
    String key = UUID.randomUUID().toString();

    transfer(ANA, key, "{\"to\": \"luis\"}");
    assertThat(transfer(LUIS, key, "{\"to\": \"luis\"}"))
        .hasStatus(201)
        .doesNotContainHeader("Idempotent-Replayed");
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(2);
  }

  @Test
  void aMoneyMovingRequestNeedsAValidKey() {
    assertThat(
            mvc.post()
                .uri("/test/transfers")
                .principal(ANA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"to\": \"luis\"}"))
        .hasStatus(400)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("idempotency_key_required");
    assertThat(transfer(ANA, "not-a-uuid", "{\"to\": \"luis\"}"))
        .hasStatus(400)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("idempotency_key_invalid");
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(0);
  }

  @Test
  void aBusinessRefusalIsStoredAndReplayed() {
    String key = UUID.randomUUID().toString();

    assertThat(transfer(ANA, key, "{\"to\": \"broke\"}")).hasStatus(422);
    assertThat(transfer(ANA, key, "{\"to\": \"broke\"}"))
        .hasStatus(422)
        .hasHeader("Idempotent-Replayed", "true")
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("insufficient_funds");
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(1);
  }

  @Test
  void anUnexpectedFailureReleasesTheKeySoTheRetryRunsAgain() {
    String key = UUID.randomUUID().toString();

    assertThat(post("/test/flaky", ANA, key, "{}")).hasStatus(500);
    assertThat(post("/test/flaky", ANA, key, "{}"))
        .hasStatusOk()
        .doesNotContainHeader("Idempotent-Replayed");
    assertThat(post("/test/flaky", ANA, key, "{}")).hasHeader("Idempotent-Replayed", "true");
    assertThat(IdempotencyTestApplication.FAILURES).hasValue(2);
  }

  @Test
  void concurrentRequestsWithTheSameKeyRunOnce() throws Exception {
    String key = UUID.randomUUID().toString();
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Integer>> statuses = new ArrayList<>();
    try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 10; i++) {
        statuses.add(
            threads.submit(() -> {
              start.await();
              return transfer(ANA, key, "{\"to\": \"luis\", \"slowMillis\": 300}")
                  .getResponse()
                  .getStatus();
            }));
      }
      start.countDown();
    }

    List<Integer> results = new ArrayList<>();
    for (Future<Integer> status : statuses) {
      results.add(status.get());
    }
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(1);
    assertThat(results).containsOnly(201, 409).contains(201);
  }

  @Test
  void anAbandonedClaimCanBeTakenOverAfterItsLease() throws Exception {
    String key = UUID.randomUUID().toString();
    ServiceDatabase payment = POSTGRES.database("payment");
    try (var owner =
            DriverManager.getConnection(
                payment.jdbcUrl(), payment.ownerUser(), payment.ownerPassword());
        var claim =
            owner.prepareStatement(
                "INSERT INTO idempotency_key"
                    + " (scope, client_key, request_hash, http_method, request_path, locked_until)"
                    + " VALUES ('user-ana', ?, ?, 'POST', '/test/transfers', now() - interval '1 minute')")) {
      claim.setObject(1, UUID.fromString(key));
      claim.setBytes(
          2,
          RequestFingerprint.of(
              "POST", "/test/transfers", "{\"to\": \"luis\"}".getBytes(StandardCharsets.UTF_8)));
      claim.executeUpdate();
    }

    assertThat(transfer(ANA, key, "{\"to\": \"luis\"}")).hasStatus(201);
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(1);
  }

  @Test
  void endpointsWithoutTheAnnotationIgnoreTheHeader() {
    String key = UUID.randomUUID().toString();

    assertThat(post("/test/not-idempotent", ANA, key, "{}")).hasStatusOk();
    assertThat(post("/test/not-idempotent", ANA, key, "{}"))
        .hasStatusOk()
        .doesNotContainHeader("Idempotent-Replayed");
  }

  @Test
  void theQueryStringIsPartOfTheRequest() {
    String key = UUID.randomUUID().toString();

    assertThat(post("/test/transfers?channel=app", ANA, key, "{\"to\": \"luis\"}")).hasStatus(201);
    assertThat(post("/test/transfers?channel=app", ANA, key, "{\"to\": \"luis\"}"))
        .hasHeader("Idempotent-Replayed", "true");
    assertThat(post("/test/transfers?channel=web", ANA, key, "{\"to\": \"luis\"}")).hasStatus(409);
  }

  @Test
  void aResponseWithoutBodyIsReplayedToo() {
    String key = UUID.randomUUID().toString();

    assertThat(post("/test/acknowledge", ANA, key, "{}")).hasStatus(204);
    assertThat(post("/test/acknowledge", ANA, key, "{}"))
        .hasStatus(204)
        .hasHeader("Idempotent-Replayed", "true")
        .doesNotContainHeader("Location");
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(1);
  }

  @Test
  void aBodyOverTheLimitIsRefused() {
    String large = "{\"to\": \"" + "x".repeat(100) + "\"}";

    assertThat(transfer(ANA, UUID.randomUUID().toString(), large))
        .hasStatus(400)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("payload_too_large");
    assertThat(IdempotencyTestApplication.TRANSFERS).hasValue(0);
  }

  @Test
  void readsAreNeverTouched() {
    assertThat(
            mvc.get()
                .uri("/test/transfers")
                .principal(ANA)
                .header("Idempotency-Key", UUID.randomUUID().toString()))
        .hasStatusOk()
        .doesNotContainHeader("Idempotent-Replayed");
  }

  @Test
  void configurationHasSafeDefaults() {
    IdempotencyProperties defaults = new IdempotencyProperties(null, null, null);

    assertThat(defaults.lease()).hasSeconds(30);
    assertThat(defaults.retention()).hasDays(2);
    assertThat(defaults.maxBodySize()).isEqualTo(1024 * 1024);
  }

  @Test
  void keysArePurgedAfterTheirRetention() throws Exception {
    transfer(ANA, UUID.randomUUID().toString(), "{\"to\": \"luis\"}");
    ServiceDatabase payment = POSTGRES.database("payment");
    try (var owner =
            DriverManager.getConnection(
                payment.jdbcUrl(), payment.ownerUser(), payment.ownerPassword());
        var sql = owner.createStatement()) {
      sql.execute("UPDATE idempotency_key SET created_at = now() - interval '30 days'");
    }

    assertThat(purger.purge()).isPositive();
    assertThat(jdbc.sql("SELECT count(*) FROM idempotency_key").query(Long.class).single())
        .isZero();
    assertThat(jdbc.sql("SELECT count(*) FROM idempotent_response").query(Long.class).single())
        .isZero();
  }

  private MvcTestResult transfer(Principal caller, String key, String body) {
    return post("/test/transfers", caller, key, body);
  }

  private MvcTestResult post(String path, Principal caller, String key, String body) {
    return mvc.post()
        .uri(path)
        .principal(caller)
        .header("Idempotency-Key", key)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  private static String body(MvcTestResult result) {
    try {
      return result.getResponse().getContentAsString();
    } catch (java.io.UnsupportedEncodingException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
