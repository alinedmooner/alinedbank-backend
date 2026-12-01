package dev.alinedbank.account.ledger;

import dev.alinedbank.platform.security.ServiceRestClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds the ledger client with this service's client-credentials token. */
@Configuration
class LedgerConfiguration {

  /** Creates the configuration. */
  LedgerConfiguration() {}

  /**
   * The ledger.
   *
   * @param clients builds clients that carry this service's token
   * @param properties where the ledger is
   * @return the client
   */
  @Bean
  Ledger ledger(ServiceRestClients clients, LedgerProperties properties) {
    return new HttpLedger(clients.forRegistration(properties.registration(), properties.baseUrl()));
  }
}
