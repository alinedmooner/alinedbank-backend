package dev.alinedbank.account.ledger;

import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import java.util.Currency;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * The ledger over its internal API ({@code /internal/v1/accounts}), with this service's own token.
 * A server error, a timeout or a refused connection becomes {@code ledger_unavailable} (503); a
 * client error is a bug in this service and stays an internal error.
 */
public class HttpLedger implements Ledger {

  /** The client, with the ledger's base URL and this service's token. */
  private final RestClient client;

  /**
   * Creates the client.
   *
   * @param client a client with the ledger's base URL and this service's token
   */
  public HttpLedger(RestClient client) {
    this.client = client;
  }

  @Override
  public UUID openAccount(UUID ownerRef, Currency currency) {
    try {
      OpenedAccount opened =
          client
              .post()
              .uri("/internal/v1/accounts")
              .contentType(MediaType.APPLICATION_JSON)
              .body(new OpenAccount(ownerRef, currency.getCurrencyCode()))
              .retrieve()
              .body(OpenedAccount.class);
      if (opened == null) {
        throw new IllegalStateException("The ledger opened an account without saying which");
      }
      return opened.id();
    } catch (HttpClientErrorException refused) {
      throw new IllegalStateException("The ledger refused to open an account", refused);
    } catch (RestClientException failure) {
      throw unavailable(failure);
    }
  }

  @Override
  public LedgerBalance balance(UUID ledgerAccountId) {
    try {
      BalanceView view =
          client
              .get()
              .uri("/internal/v1/accounts/{id}/balance", ledgerAccountId)
              .retrieve()
              .body(BalanceView.class);
      if (view == null) {
        throw new IllegalStateException("The ledger answered a balance without a body");
      }
      return new LedgerBalance(
          view.ledgerBalance().toMoney(),
          view.available().toMoney(),
          view.overdraftLimit().toMoney());
    } catch (HttpClientErrorException refused) {
      throw new IllegalStateException("The ledger refused to read a balance", refused);
    } catch (RestClientException failure) {
      throw unavailable(failure);
    }
  }

  /**
   * Builds the failure for a ledger that failed or did not answer.
   *
   * @param cause what went wrong
   * @return the failure, a 503 for the caller
   */
  private static DomainException unavailable(RestClientException cause) {
    DomainException failure =
        new DomainException(
            ErrorCategory.UNAVAILABLE,
            "ledger_unavailable",
            "Balances are not available right now; try again in a moment");
    failure.initCause(cause);
    return failure;
  }

  /**
   * The ledger's request to open an account.
   *
   * @param ownerRef the account of account-service
   * @param currency its ISO 4217 currency
   */
  record OpenAccount(UUID ownerRef, String currency) {}

  /**
   * The part of the ledger's answer this service needs.
   *
   * @param id the ledger account's identifier
   */
  record OpenedAccount(UUID id) {}

  /**
   * The ledger's balances.
   *
   * @param ledgerBalance the sum of booked entries
   * @param available what can be spent now
   * @param overdraftLimit the overdraft limit
   */
  record BalanceView(MoneyView ledgerBalance, MoneyView available, MoneyView overdraftLimit) {}

  /**
   * An amount as the ledger writes it.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record MoneyView(long amountMinor, String currency) {

    /**
     * Converts to money.
     *
     * @return the amount
     */
    Money toMoney() {
      return Money.of(amountMinor, currency);
    }
  }
}
