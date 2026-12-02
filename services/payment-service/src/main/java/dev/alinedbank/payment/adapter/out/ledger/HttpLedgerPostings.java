package dev.alinedbank.payment.adapter.out.ledger;

import dev.alinedbank.payment.application.LedgerPostings;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Deposits over the ledger's internal API, with this service's own token: a {@code DEPOSIT} that
 * debits the currency's {@code NOSTRO} system account, looked up once in the chart of accounts, and
 * credits the beneficiary. The ledger answers a repeated key with the first transaction.
 */
public class HttpLedgerPostings implements LedgerPostings {

  /** The client, with the ledger's base URL and this service's token. */
  private final RestClient client;

  /** The nostro of each currency, which never changes. */
  private final Map<Currency, UUID> nostros = new ConcurrentHashMap<>();

  /**
   * Creates the client.
   *
   * @param client a client with the ledger's base URL and this service's token
   */
  public HttpLedgerPostings(RestClient client) {
    this.client = client;
  }

  @Override
  public UUID deposit(
      String idempotencyKey, Currency currency, UUID creditTo, Money amount, String externalRef) {
    try {
      UUID nostro = nostros.computeIfAbsent(currency, this::nostroOf);
      MoneyView money = new MoneyView(amount.amountMinor(), amount.currency().getCurrencyCode());
      Posted posted =
          client
              .post()
              .uri("/internal/v1/transactions")
              .contentType(MediaType.APPLICATION_JSON)
              .body(
                  new Deposit(
                      idempotencyKey,
                      "DEPOSIT",
                      externalRef,
                      List.of(new Leg(nostro, "DEBIT", money), new Leg(creditTo, "CREDIT", money))))
              .retrieve()
              .body(Posted.class);
      if (posted == null) {
        throw new IllegalStateException("The ledger recorded a deposit without saying which");
      }
      return posted.id();
    } catch (HttpClientErrorException refused) {
      throw new IllegalStateException(
          "The ledger refused a deposit: " + refused.getMessage(), refused);
    } catch (RestClientException failure) {
      DomainException unavailable =
          new DomainException(
              ErrorCategory.UNAVAILABLE, "ledger_unavailable", "The ledger did not answer");
      unavailable.initCause(failure);
      throw unavailable;
    }
  }

  /**
   * Looks the nostro of a currency up in the chart of accounts.
   *
   * @param currency the currency
   * @return its nostro's identifier
   */
  private UUID nostroOf(Currency currency) {
    SystemAccounts chart =
        client
            .get()
            .uri("/internal/v1/system-accounts?currency={currency}", currency.getCurrencyCode())
            .retrieve()
            .body(SystemAccounts.class);
    String code = currency.getCurrencyCode() + ".NOSTRO";
    return (chart == null ? List.<SystemAccount>of() : chart.items())
        .stream()
            .filter(account -> code.equals(account.code()))
            .map(SystemAccount::id)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("The ledger has no " + code));
  }

  /**
   * The ledger's posting request.
   *
   * @param idempotencyKey the key
   * @param type the transaction type
   * @param externalRef the rail message
   * @param entries the debit and the credit
   */
  record Deposit(String idempotencyKey, String type, String externalRef, List<Leg> entries) {}

  /**
   * One entry.
   *
   * @param accountId the ledger account
   * @param side {@code DEBIT} or {@code CREDIT}
   * @param amount the amount
   */
  record Leg(UUID accountId, String side, MoneyView amount) {}

  /**
   * An amount.
   *
   * @param amountMinor minor units
   * @param currency ISO 4217 code
   */
  record MoneyView(long amountMinor, String currency) {}

  /**
   * The part of the ledger's answer this service needs.
   *
   * @param id the transaction
   */
  record Posted(UUID id) {}

  /**
   * The chart of accounts of a currency.
   *
   * @param items the system accounts
   */
  record SystemAccounts(List<SystemAccount> items) {}

  /**
   * A system account.
   *
   * @param id its identifier
   * @param code its code, for example {@code EUR.NOSTRO}
   */
  record SystemAccount(UUID id, String code) {}
}
