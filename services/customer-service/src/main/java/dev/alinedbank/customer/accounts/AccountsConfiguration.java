package dev.alinedbank.customer.accounts;

import dev.alinedbank.platform.security.ServiceRestClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds account-service's client with this service's client-credentials token. */
@Configuration
class AccountsConfiguration {

  /** Creates the configuration. */
  AccountsConfiguration() {}

  /**
   * account-service.
   *
   * @param clients builds clients with this service's token
   * @param properties where account-service is
   * @return the opener
   */
  @Bean
  AccountOpener accountOpener(ServiceRestClients clients, AccountsProperties properties) {
    return new HttpAccountOpener(
        clients.forRegistration(properties.registration(), properties.baseUrl()));
  }
}
