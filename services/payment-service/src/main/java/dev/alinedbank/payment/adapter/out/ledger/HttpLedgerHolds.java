package dev.alinedbank.payment.adapter.out.ledger;

import dev.alinedbank.payment.application.LedgerHolds;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * The ledger's holds API, with this service's token ({@code ledger:post}). The ledger's refusals
 * the customer must understand keep their codes; others are bugs.
 */
public class HttpLedgerHolds implements LedgerHolds {

  /** Refusals passed on with their code and category. */
  private static final Set<String> PASSED_ON =
      Set.of("insufficient_funds", "account_not_open", "hold_not_active");

  /** The client, with the ledger's base URL and this service's token. */
  private final RestClient client;

  /**
   * Creates the client.
   *
   * @param client a client with the ledger's base URL and this service's token
   */
  public HttpLedgerHolds(RestClient client) {
    this.client = client;
  }

  @Override
  public UUID place(
      String idempotencyKey,
      UUID ledgerAccountId,
      Money amount,
      Instant expiresAt,
      String externalRef) {
    Placed placed =
        call(() ->
            client
                .post()
                .uri("/internal/v1/holds")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                    new Place(
                        idempotencyKey,
                        ledgerAccountId,
                        MoneyView.of(amount),
                        expiresAt,
                        externalRef))
                .retrieve()
                .body(Placed.class));
    if (placed == null) {
      throw new IllegalStateException("The ledger placed a hold without saying which");
    }
    return placed.id();
  }

  @Override
  public void capture(
      UUID hold, String idempotencyKey, Money amount, UUID counterpartyLedgerAccountId) {
    call(() ->
        client
            .post()
            .uri("/internal/v1/holds/{id}/capture", hold)
            .contentType(MediaType.APPLICATION_JSON)
            .body(new Capture(idempotencyKey, MoneyView.of(amount), counterpartyLedgerAccountId))
            .retrieve()
            .toBodilessEntity());
  }

  @Override
  public void release(UUID hold) {
    try {
      call(() ->
          client.post().uri("/internal/v1/holds/{id}/release", hold).retrieve().toBodilessEntity());
    } catch (DomainException refused) {
      if (!"hold_not_active".equals(refused.code())) {
        throw refused;
      }
    }
  }

  /**
   * Calls the ledger and translates its failures.
   *
   * @param <T> what the call answers
   * @param request the call
   * @return its answer
   */
  private <T extends @Nullable Object> T call(Request<T> request) {
    try {
      return request.send();
    } catch (HttpClientErrorException refused) {
      @SuppressWarnings("unchecked")
      Map<String, Object> problem = refused.getResponseBodyAs(Map.class);
      String code = problem == null ? null : Objects.toString(problem.get("code"), null);
      if (code != null && PASSED_ON.contains(code)) {
        DomainException passed =
            new DomainException(
                code.equals("insufficient_funds")
                    ? ErrorCategory.UNPROCESSABLE
                    : ErrorCategory.CONFLICT,
                code,
                code.equals("insufficient_funds")
                    ? "There is not enough money in the account"
                    : "The account cannot take part in the payment");
        passed.initCause(refused);
        throw passed;
      }
      throw new IllegalStateException("The ledger refused a hold operation: " + code, refused);
    } catch (RestClientException failure) {
      DomainException unavailable =
          new DomainException(
              ErrorCategory.UNAVAILABLE, "ledger_unavailable", "The ledger did not answer");
      unavailable.initCause(failure);
      throw unavailable;
    }
  }

  /**
   * A call to the ledger.
   *
   * @param <T> what it answers
   */
  @FunctionalInterface
  private interface Request<T extends @Nullable Object> {

    /**
     * Sends it.
     *
     * @return the answer
     */
    T send();
  }

  /**
   * An amount, as the ledger takes it.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record MoneyView(long amountMinor, String currency) {

    /**
     * Converts an amount.
     *
     * @param money the amount
     * @return its view
     */
    static MoneyView of(Money money) {
      return new MoneyView(money.amountMinor(), money.currency().getCurrencyCode());
    }
  }

  /**
   * The ledger's request to place a hold.
   *
   * @param idempotencyKey the key
   * @param accountId the ledger account
   * @param amount the amount
   * @param expiresAt when the ledger releases it
   * @param externalRef the payment's reference
   */
  record Place(
      String idempotencyKey,
      UUID accountId,
      MoneyView amount,
      Instant expiresAt,
      String externalRef) {}

  /**
   * The ledger's answer.
   *
   * @param id the hold
   */
  record Placed(UUID id) {}

  /**
   * The ledger's request to capture a hold.
   *
   * @param idempotencyKey the key
   * @param amount the amount moved
   * @param counterpartyAccountId the account credited
   */
  record Capture(String idempotencyKey, MoneyView amount, UUID counterpartyAccountId) {}
}
