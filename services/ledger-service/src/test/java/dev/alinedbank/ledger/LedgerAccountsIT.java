package dev.alinedbank.ledger;

import static dev.alinedbank.ledger.LedgerFixtures.EUR;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_CLEARING;
import static dev.alinedbank.ledger.LedgerFixtures.EUR_NOSTRO;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import dev.alinedbank.ledger.application.HoldOperations;
import dev.alinedbank.ledger.application.HoldOperations.PlaceHold;
import dev.alinedbank.ledger.application.Posting;
import dev.alinedbank.ledger.application.Posting.Leg;
import dev.alinedbank.ledger.application.Posting.PostingRequest;
import dev.alinedbank.ledger.domain.Side;
import dev.alinedbank.platform.money.Money;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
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
 * Customer ledger accounts over the internal API. account-service opens one per customer account
 * with the {@code ledger:accounts} scope, idempotently by its own identifier (the owner). Services
 * with {@code ledger:read} read an account, its balance, and its entries newest first, a page at a
 * time.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LedgerAccountsIT {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }

  @Autowired MockMvcTester mvc;
  @Autowired Posting posting;
  @Autowired HoldOperations holds;

  @Test
  void opensACustomerAccountOncePerOwner() {
    UUID owner = UUID.randomUUID();

    MvcTestResult opened = open(owner, "EUR");

    assertThat(opened).hasStatus(201);
    String id = idFromLocation(opened);
    assertThat(opened).bodyJson().extractingPath("$.code").isEqualTo("CUS." + owner);
    assertThat(opened).bodyJson().extractingPath("$.ownerRef").isEqualTo(owner.toString());
    assertThat(opened).bodyJson().extractingPath("$.accountClass").isEqualTo("LIABILITY");
    assertThat(opened).bodyJson().extractingPath("$.status").isEqualTo("OPEN");
    assertThat(open(owner, "EUR")).hasStatusOk().bodyJson().extractingPath("$.id").isEqualTo(id);
    assertThat(open(owner, "MXN"))
        .hasStatus(409)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("owner_has_account");
    assertThat(open(UUID.randomUUID(), "USD"))
        .hasStatus(422)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("unsupported_currency");
    assertThat(read("/internal/v1/accounts/" + id))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.currency")
        .isEqualTo("EUR");
    assertThat(read("/internal/v1/accounts/" + UUID.randomUUID()))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
  }

  @Test
  void openingNeedsTheLedgerAccountsScope() {
    assertThat(
            mvc.post()
                .uri("/internal/v1/accounts")
                .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:post")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), "EUR")))
        .hasStatus(403);
  }

  @Test
  void readsTheBalanceWithHoldsAndOverdraft() {
    UUID ana = UUID.fromString(idFromLocation(open(UUID.randomUUID(), "EUR")));
    move("fund:" + ana, EUR_NOSTRO, ana, 10_000);
    holds.place(
        new PlaceHold(
            "card:" + ana,
            ana,
            Money.of(3_000, EUR),
            Clock.systemUTC().instant().plus(Duration.ofDays(7)),
            null));

    MvcTestResult balance = read("/internal/v1/accounts/" + ana + "/balance");

    assertThat(balance).hasStatusOk();
    assertThat(balance).bodyJson().extractingPath("$.ledgerBalance.amountMinor").isEqualTo(10_000);
    assertThat(balance).bodyJson().extractingPath("$.held.amountMinor").isEqualTo(3_000);
    assertThat(balance).bodyJson().extractingPath("$.available.amountMinor").isEqualTo(7_000);
    assertThat(balance).bodyJson().extractingPath("$.available.currency").isEqualTo("EUR");
    assertThat(read("/internal/v1/accounts/" + UUID.randomUUID() + "/balance")).hasStatus(404);
  }

  @Test
  void listsEntriesNewestFirstAPageAtATime() {
    UUID ana = UUID.fromString(idFromLocation(open(UUID.randomUUID(), "EUR")));
    move("first:" + ana, EUR_NOSTRO, ana, 100);
    move("second:" + ana, EUR_NOSTRO, ana, 200);
    move("third:" + ana, ana, EUR_CLEARING, 50);

    MvcTestResult first = read("/internal/v1/accounts/" + ana + "/entries?limit=2");

    assertThat(first).hasStatusOk();
    assertThat(first).bodyJson().extractingPath("$.items.length()").isEqualTo(2);
    assertThat(first).bodyJson().extractingPath("$.items[0].side").isEqualTo("DEBIT");
    assertThat(first).bodyJson().extractingPath("$.items[0].amount.amountMinor").isEqualTo(50);
    assertThat(first).bodyJson().extractingPath("$.items[1].amount.amountMinor").isEqualTo(200);
    assertThat(first).bodyJson().extractingPath("$.items[1].type").isEqualTo("INTERNAL_TRANSFER");
    assertThat(first).bodyJson().extractingPath("$.pageInfo.hasMore").isEqualTo(true);
    String cursor =
        String.valueOf(
            requireNonNull(
                com.jayway.jsonpath.JsonPath.read(
                    first.getResponse().getContentAsString(), "$.pageInfo.nextCursor")));

    MvcTestResult second =
        read("/internal/v1/accounts/" + ana + "/entries?limit=2&cursor=" + cursor);

    assertThat(second).bodyJson().extractingPath("$.items.length()").isEqualTo(1);
    assertThat(second).bodyJson().extractingPath("$.items[0].amount.amountMinor").isEqualTo(100);
    assertThat(second).bodyJson().extractingPath("$.pageInfo.hasMore").isEqualTo(false);
  }

  private MvcTestResult open(UUID owner, String currency) {
    return mvc.post()
        .uri("/internal/v1/accounts")
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:accounts")))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body(owner, currency))
        .exchange();
  }

  private static String body(UUID owner, String currency) {
    return """
    {"ownerRef": "%s", "currency": "%s"}
    """
        .formatted(owner, currency);
  }

  private MvcTestResult read(String uri) {
    return mvc.get()
        .uri(uri)
        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_ledger:read")))
        .exchange();
  }

  private void move(String key, UUID from, UUID to, long amount) {
    posting.post(
        new PostingRequest(
            key,
            "INTERNAL_TRANSFER",
            null,
            List.of(
                new Leg(from, Side.DEBIT, Money.of(amount, EUR)),
                new Leg(to, Side.CREDIT, Money.of(amount, EUR)))));
  }

  private static String idFromLocation(MvcTestResult created) {
    return requireNonNull(created.getResponse().getHeader("Location")).replaceAll(".*/", "");
  }
}
