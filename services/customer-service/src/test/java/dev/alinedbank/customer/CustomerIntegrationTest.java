package dev.alinedbank.customer;

import dev.alinedbank.customer.accounts.AccountOpener;
import dev.alinedbank.customer.kyc.KycProvider;
import dev.alinedbank.customer.kyc.KycProvider.ProviderSession;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of customer-service's integration tests: one Spring context against the one PostgreSQL
 * container, with the KYC provider and account-service in memory.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(CustomerIntegrationTest.Doubles.class)
abstract class CustomerIntegrationTest {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    CustomerDatabase.register(registry);
  }

  /** The verifications started at the KYC provider, by customer. */
  static final List<UUID> VERIFICATIONS = Collections.synchronizedList(new ArrayList<>());

  /** The accounts opened, as "customer product". */
  static final List<String> OPENED = Collections.synchronizedList(new ArrayList<>());

  /** In-memory KYC provider and account-service. */
  @TestConfiguration
  static class Doubles {

    @Bean
    @Primary
    KycProvider inMemoryKycProvider() {
      return (customer, details) -> {
        VERIFICATIONS.add(customer);
        return new ProviderSession(
            "kyc-" + UUID.randomUUID(), "https://kyc.example.test/capture/" + customer);
      };
    }

    @Bean
    @Primary
    AccountOpener inMemoryAccountOpener() {
      return (customer, productCode) -> OPENED.add(customer + " " + productCode);
    }
  }
}
