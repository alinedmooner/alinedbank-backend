package dev.alinedbank.customer.kyc;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Builds the KYC provider's client. */
@Configuration
class KycConfiguration {

  /** Creates the configuration. */
  KycConfiguration() {}

  /**
   * The provider. The simulated one takes no credentials; a real one would get its own here.
   *
   * @param builder builds the client, with the platform's timeouts
   * @param properties where the provider is
   * @return the provider
   */
  @Bean
  KycProvider kycProvider(RestClient.Builder builder, KycProperties properties) {
    return new HttpKycProvider(builder.baseUrl(properties.baseUrl()).build());
  }
}
