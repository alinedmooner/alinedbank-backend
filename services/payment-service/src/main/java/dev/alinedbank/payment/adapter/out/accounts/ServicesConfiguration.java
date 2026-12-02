package dev.alinedbank.payment.adapter.out.accounts;

import dev.alinedbank.payment.adapter.out.codes.HttpOneTimeCodeSender;
import dev.alinedbank.payment.adapter.out.ledger.HttpLedgerHolds;
import dev.alinedbank.payment.adapter.out.ledger.HttpLedgerPostings;
import dev.alinedbank.payment.application.LedgerHolds;
import dev.alinedbank.payment.application.LedgerPostings;
import dev.alinedbank.payment.application.OneTimeCodeSender;
import dev.alinedbank.platform.security.ServiceRestClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Clients of the services payment-service calls, all with its one client-credentials token (scopes
 * {@code ledger:read}, {@code ledger:post} and {@code accounts:read}).
 */
@Configuration
class ServicesConfiguration {

  /** Creates the configuration. */
  ServicesConfiguration() {}

  /**
   * account-service, by number and by id.
   *
   * @param clients builds clients with this service's token
   * @param properties where the services are
   * @return the directory
   */
  @Bean
  HttpAccountDirectory accountDirectory(ServiceRestClients clients, ServicesProperties properties) {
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

  /**
   * The ledger's holds.
   *
   * @param clients builds clients with this service's token
   * @param properties where the services are
   * @return the holds
   */
  @Bean
  LedgerHolds ledgerHolds(ServiceRestClients clients, ServicesProperties properties) {
    return new HttpLedgerHolds(
        clients.forRegistration(properties.registration(), properties.ledgerUrl()));
  }

  /**
   * The SMS gateway. The simulated one takes no credentials.
   *
   * @param builder builds the client, with the platform's timeouts
   * @param properties where the gateway is
   * @return the sender
   */
  @Bean
  OneTimeCodeSender oneTimeCodeSender(RestClient.Builder builder, ServicesProperties properties) {
    return new HttpOneTimeCodeSender(builder.baseUrl(properties.smsUrl()).build());
  }
}
