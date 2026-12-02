package dev.alinedbank.account;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.jayway.jsonpath.JsonPath;
import dev.alinedbank.account.history.MovementProjection;
import dev.alinedbank.events.EntryPosted;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The customer's movements, projected from the ledger's {@code ledger.entry-posted.v1} events and
 * served as the front-end's {@code TransactionPage}: newest first, a cursor page at a time,
 * filtered by dates in the account's time zone, direction and text. A reversed movement shows as
 * {@code REVERSED} and its reversal as a movement of its own. A repeated event changes nothing.
 */
class MovementsIT extends AccountIntegrationTest {

  @Autowired MockMvcTester mvc;
  @Autowired MovementProjection projection;

  private UUID ana;
  private UUID account;
  private final UUID deposit = UUID.randomUUID();
  private final UUID transfer = UUID.randomUUID();
  private final UUID card = UUID.randomUUID();
  private final UUID reversal = UUID.randomUUID();

  @BeforeEach
  void aMonthOfMovements() throws Exception {
    ana = UUID.randomUUID();
    account = UUID.fromString(openAccount(ana));
    projection.record(
        event(
            deposit,
            "DEPOSIT",
            "CREDIT",
            125_050,
            125_050,
            "SIM-E2E-1",
            null,
            "2026-11-28T10:00:00Z"));
    projection.record(
        event(
            transfer,
            "INTERNAL_TRANSFER",
            "DEBIT",
            2_500,
            122_550,
            "p2p-7",
            null,
            "2026-11-29T23:30:00Z"));
    projection.record(
        event(
            card, "HOLD_CAPTURE", "DEBIT", 1_000, 121_550, "auth-9", null, "2026-11-30T12:00:00Z"));
    projection.record(
        event(
            reversal,
            "REVERSAL",
            "CREDIT",
            2_500,
            124_050,
            "p2p-7",
            transfer,
            "2026-12-01T08:00:00Z"));
  }

  @Test
  void movementsComeNewestFirstWithTheirStatusDescriptionAndBalance() throws Exception {
    MvcTestResult page = transactions("");

    assertThat(page).hasStatusOk();
    String body = page.getResponse().getContentAsString();
    List<String> descriptions = JsonPath.read(body, "$.items[*].description");
    assertThat(descriptions)
        .containsExactly("Reversal", "Card payment", "Transfer", "Incoming transfer");
    List<String> statuses = JsonPath.read(body, "$.items[*].status");
    assertThat(statuses).containsExactly("BOOKED", "BOOKED", "REVERSED", "BOOKED");
    assertThat(page).bodyJson().extractingPath("$.items[3].direction").isEqualTo("CREDIT");
    assertThat(page).bodyJson().extractingPath("$.items[3].amount.amountMinor").isEqualTo(125_050);
    assertThat(page).bodyJson().extractingPath("$.items[3].amount.currency").isEqualTo("EUR");
    assertThat(page).bodyJson().extractingPath("$.items[3].reference").isEqualTo("SIM-E2E-1");
    assertThat(page)
        .bodyJson()
        .extractingPath("$.items[3].balanceAfter.amountMinor")
        .isEqualTo(125_050);
    assertThat(page)
        .bodyJson()
        .extractingPath("$.items[3].bookedAt")
        .isEqualTo("2026-11-28T10:00:00Z");
    assertThat(page).bodyJson().extractingPath("$.items[3].valueDate").isEqualTo("2026-11-28");
    assertThat(page).bodyJson().extractingPath("$.page.hasMore").isEqualTo(false);
  }

  @Test
  void aRepeatedEventChangesNothing() throws Exception {
    projection.record(
        event(
            deposit,
            "DEPOSIT",
            "CREDIT",
            125_050,
            125_050,
            "SIM-E2E-1",
            null,
            "2026-11-28T10:00:00Z"));

    List<String> ids =
        JsonPath.read(transactions("").getResponse().getContentAsString(), "$.items[*].id");
    assertThat(ids).hasSize(4).doesNotHaveDuplicates();
  }

  @Test
  void pagesFollowTheCursor() throws Exception {
    MvcTestResult first = transactions("limit=3");
    assertThat(first).bodyJson().extractingPath("$.page.hasMore").isEqualTo(true);
    String cursor = JsonPath.read(first.getResponse().getContentAsString(), "$.page.nextCursor");

    MvcTestResult second = transactions("limit=3&cursor=" + cursor);

    assertThat(second).bodyJson().extractingPath("$.items.length()").isEqualTo(1);
    assertThat(second)
        .bodyJson()
        .extractingPath("$.items[0].description")
        .isEqualTo("Incoming transfer");
    assertThat(second).bodyJson().extractingPath("$.page.hasMore").isEqualTo(false);
    assertThat(transactions("cursor=not-a-cursor")).hasStatus(400);
  }

  @Test
  void filtersByDirectionTextAndDatesInTheAccountsTimeZone() throws Exception {
    assertThat(descriptions("direction=CREDIT")).containsExactly("Reversal", "Incoming transfer");
    assertThat(descriptions("q=CARD")).containsExactly("Card payment");
    assertThat(descriptions("q=sim-e2e")).containsExactly("Incoming transfer");
    // 2026-11-29T23:30Z is already 30 November in Madrid.
    assertThat(descriptions("from=2026-11-30&to=2026-11-30"))
        .containsExactly("Card payment", "Transfer");
    assertThat(transactions("direction=SIDEWAYS")).hasStatus(400);
  }

  @Test
  void onlyTheAccountsCustomerSeesItsMovements() {
    assertThat(
            mvc.get()
                .uri("/api/v1/accounts/" + account + "/transactions")
                .with(jwt().jwt(token -> token.claim("customer_id", UUID.randomUUID().toString()))))
        .hasStatus(404)
        .bodyJson()
        .extractingPath("$.code")
        .isEqualTo("account_not_found");
  }

  private List<String> descriptions(String query) throws Exception {
    return JsonPath.read(
        transactions(query).getResponse().getContentAsString(), "$.items[*].description");
  }

  private MvcTestResult transactions(String query) {
    return mvc.get()
        .uri("/api/v1/accounts/" + account + "/transactions" + (query.isEmpty() ? "" : "?" + query))
        .with(jwt().jwt(token -> token.claim("customer_id", ana.toString())))
        .exchange();
  }

  private String openAccount(UUID customer) throws Exception {
    MvcTestResult opened =
        mvc.post()
            .uri("/internal/v1/accounts")
            .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_accounts:open")))
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"customerId\": \"" + customer + "\", \"productCode\": \"ES_CURRENT\"}")
            .exchange();
    return requireNonNull(JsonPath.read(opened.getResponse().getContentAsString(), "$.id"));
  }

  private EntryPosted event(
      UUID transaction,
      String type,
      String side,
      long amount,
      long balanceAfter,
      String reference,
      @Nullable UUID reverses,
      String at) {
    return EntryPosted.newBuilder()
        .setEventId(
            UUID.nameUUIDFromBytes(
                    (transaction + type).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString())
        .setOccurredAt(Instant.parse(at))
        .setSchemaVersion(1)
        .setAccountId(UUID.randomUUID().toString())
        .setOwnerRef(account.toString())
        .setTransactionId(transaction.toString())
        .setLineNumber(2)
        .setTransactionType(type)
        .setEffectiveAt(Instant.parse(at))
        .setExternalRef(reference)
        .setReversesTransactionId(reverses == null ? null : reverses.toString())
        .setSide(side)
        .setAmountMinor(amount)
        .setCurrency("EUR")
        .setLedgerBalanceMinor(balanceAfter)
        .build();
  }
}
