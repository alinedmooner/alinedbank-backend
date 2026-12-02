package dev.alinedbank.payment.adapter.out.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * The ledger's holds: placing, capturing towards another account and releasing. The ledger's
 * refusals that the customer must understand keep their codes; a hold that is no longer active
 * needs no release; a ledger that does not answer is unavailable.
 */
class HttpLedgerHoldsTest {

  private static final MediaType PROBLEM = MediaType.APPLICATION_PROBLEM_JSON;

  private final RestClient.Builder builder = RestClient.builder().baseUrl("http://ledger.test");
  private final MockRestServiceServer ledger = MockRestServiceServer.bindTo(builder).build();
  private final HttpLedgerHolds holds = new HttpLedgerHolds(builder.build());
  private final UUID account = UUID.randomUUID();
  private final UUID hold = UUID.randomUUID();

  @Test
  void placesAHoldWithItsKeyAndExpiry() {
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(
            content()
                .json(
                    """
                    {"idempotencyKey": "payment:p-1:hold", "accountId": "%s",
                     "amount": {"amountMinor": 2500, "currency": "EUR"},
                     "expiresAt": "2026-12-01T10:15:00Z", "externalRef": "E2E-1"}
                    """
                        .formatted(account)))
        .andRespond(
            withStatus(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"id\": \"%s\", \"status\": \"ACTIVE\"}".formatted(hold)));

    assertThat(
            holds.place(
                "payment:p-1:hold",
                account,
                Money.of(2_500, "EUR"),
                Instant.parse("2026-12-01T10:15:00Z"),
                "E2E-1"))
        .isEqualTo(hold);
  }

  @Test
  void theCustomersRefusalsKeepTheirCodes() {
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(PROBLEM)
                .body("{\"status\": 422, \"code\": \"insufficient_funds\"}"));
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds"))
        .andRespond(
            withStatus(HttpStatus.CONFLICT)
                .contentType(PROBLEM)
                .body("{\"status\": 409, \"code\": \"account_not_open\"}"));
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(PROBLEM)
                .body("{\"status\": 422, \"code\": \"unbalanced_transaction\"}"));

    assertThatThrownBy(() -> place()).hasFieldOrPropertyWithValue("code", "insufficient_funds");
    assertThatThrownBy(() -> place()).hasFieldOrPropertyWithValue("code", "account_not_open");
    assertThatThrownBy(() -> place()).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void capturesTowardsTheCounterparty() {
    UUID counterparty = UUID.randomUUID();
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds/" + hold + "/capture"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(
            content()
                .json(
                    """
                    {"idempotencyKey": "payment:p-1:capture",
                     "amount": {"amountMinor": 2500, "currency": "EUR"},
                     "counterpartyAccountId": "%s"}
                    """
                        .formatted(counterparty)))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds/" + hold + "/capture"))
        .andRespond(
            withStatus(HttpStatus.CONFLICT)
                .contentType(PROBLEM)
                .body("{\"status\": 409, \"code\": \"hold_not_active\"}"));

    holds.capture(hold, "payment:p-1:capture", Money.of(2_500, "EUR"), counterparty);
    assertThatThrownBy(
            () -> holds.capture(hold, "payment:p-1:capture", Money.of(2_500, "EUR"), counterparty))
        .hasFieldOrPropertyWithValue("code", "hold_not_active");
  }

  @Test
  void releasingAHoldThatIsNoLongerActiveIsDone() {
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds/" + hold + "/release"))
        .andExpect(method(HttpMethod.POST))
        .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds/" + hold + "/release"))
        .andRespond(
            withStatus(HttpStatus.CONFLICT)
                .contentType(PROBLEM)
                .body("{\"status\": 409, \"code\": \"hold_not_active\"}"));

    holds.release(hold);
    assertThatCode(() -> holds.release(hold)).doesNotThrowAnyException();
  }

  @Test
  void aLedgerThatDoesNotAnswerIsUnavailable() {
    ledger.expect(requestTo("http://ledger.test/internal/v1/holds")).andRespond(withServerError());
    ledger
        .expect(requestTo("http://ledger.test/internal/v1/holds/" + hold + "/release"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> place()).hasFieldOrPropertyWithValue("code", "ledger_unavailable");
    assertThatThrownBy(() -> holds.release(hold))
        .hasFieldOrPropertyWithValue("code", "ledger_unavailable");
  }

  private UUID place() {
    return holds.place(
        "payment:p-2:hold",
        account,
        Money.of(1, "EUR"),
        Instant.parse("2026-12-01T10:15:00Z"),
        "E2E-2");
  }
}
