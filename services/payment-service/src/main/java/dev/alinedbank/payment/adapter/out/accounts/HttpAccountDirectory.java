package dev.alinedbank.payment.adapter.out.accounts;

import dev.alinedbank.payment.application.AccountDirectory;
import dev.alinedbank.payment.application.AccountOwners;
import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.OwnedAccount;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** account-service's internal API, with this service's own token ({@code accounts:read}). */
public class HttpAccountDirectory implements AccountDirectory, AccountOwners {

  /** The client, with account-service's base URL and this service's token. */
  private final RestClient client;

  /**
   * Creates the client.
   *
   * @param client a client with account-service's base URL and this service's token
   */
  public HttpAccountDirectory(RestClient client) {
    this.client = client;
  }

  @Override
  public Optional<CreditedAccount> findByNumber(String identifier) {
    try {
      Found found =
          client
              .get()
              .uri("/internal/v1/accounts?identifier={identifier}", identifier)
              .retrieve()
              .body(Found.class);
      return Optional.ofNullable(found)
          .map(account ->
              new CreditedAccount(
                  account.id(),
                  account.ledgerAccountId(),
                  Currency.getInstance(account.currency()),
                  account.status()));
    } catch (HttpClientErrorException.NotFound unknown) {
      return Optional.empty();
    } catch (RestClientException failure) {
      DomainException unavailable =
          new DomainException(
              ErrorCategory.UNAVAILABLE, "accounts_unavailable", "account-service did not answer");
      unavailable.initCause(failure);
      throw unavailable;
    }
  }

  @Override
  public Optional<OwnedAccount> findById(UUID accountId) {
    try {
      Owned found =
          client.get().uri("/internal/v1/accounts/{id}", accountId).retrieve().body(Owned.class);
      return Optional.ofNullable(found)
          .map(account ->
              new OwnedAccount(
                  account.id(),
                  account.customerId(),
                  account.ledgerAccountId(),
                  Currency.getInstance(account.currency()),
                  account.status()));
    } catch (HttpClientErrorException.NotFound unknown) {
      return Optional.empty();
    } catch (RestClientException failure) {
      DomainException unavailable =
          new DomainException(
              ErrorCategory.UNAVAILABLE, "accounts_unavailable", "account-service did not answer");
      unavailable.initCause(failure);
      throw unavailable;
    }
  }

  /**
   * account-service's account with its owner.
   *
   * @param id the account
   * @param customerId its owner
   * @param ledgerAccountId its ledger account
   * @param currency its currency
   * @param status its status
   */
  record Owned(UUID id, UUID customerId, UUID ledgerAccountId, String currency, String status) {}

  /**
   * The part of account-service's answer this service needs.
   *
   * @param id the account
   * @param ledgerAccountId its ledger account
   * @param currency its currency
   * @param status its status
   */
  record Found(UUID id, UUID ledgerAccountId, String currency, String status) {}
}
