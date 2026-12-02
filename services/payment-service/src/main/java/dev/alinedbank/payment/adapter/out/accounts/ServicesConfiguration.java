package dev.alinedbank.payment.adapter.out.accounts;

import dev.alinedbank.payment.adapter.out.ledger.HttpLedgerPostings;
import dev.alinedbank.payment.application.AccountDirectory;
import dev.alinedbank.payment.application.LedgerPostings;
import dev.alinedbank.platform.security.ServiceRestClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Clients of the services payment-service calls, all with its one client-credentials token (scopes
 * {@code ledger:read}, {@code ledger:post} and {@code accounts:read}).
 */
@Configuration
class ServicesConfiguration {

  /** Creates the configuration. */
  ServicesConfiguration() {}

  /**
   * account-service.
   *
   * @param clients builds clients with this service's token
   * @param properties where the services are
   * @return the directory
   */
  @Bean
  AccountDirectory accountDirectory(ServiceRestClients clients, ServicesProperties properties) {
    return new HttpAccountDirectory(
        clients.forRegistration(properties.registration(), properties.accountsUrl()));
  }

  /**
   * The ledger.
   *
   * @param clients builds clients with this service's token
   * @param properties where the services are
   * @return the postings
   */
  @Bean
  LedgerPostings ledgerPostings(ServiceRestClients clients, ServicesProperties properties) {
    return new HttpLedgerPostings(
        clients.forRegistration(properties.registration(), properties.ledgerUrl()));
  }
}
