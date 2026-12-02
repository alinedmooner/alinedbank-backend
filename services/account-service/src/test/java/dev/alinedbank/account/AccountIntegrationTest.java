package dev.alinedbank.account;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of account-service's integration tests: one Spring context, with MockMvc, against the one
 * PostgreSQL container, and an in-memory ledger in place of the real one. Kafka listeners do not
 * start: tests hand the ledger's events to the projection themselves.
 */
@SpringBootTest(
    properties = {
      "alinedbank.messaging.schema-registry-url=mock://account",
      "spring.kafka.admin.auto-create=false",
      "spring.kafka.listener.auto-startup=false"
    })
@AutoConfigureMockMvc
@Import(AccountIntegrationTest.LedgerDouble.class)
abstract class AccountIntegrationTest {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    AccountDatabase.register(registry);
  }

  /** Replaces the HTTP client of the ledger. */
  @TestConfiguration
  static class LedgerDouble {

    @Bean
    @Primary
    FakeLedger fakeLedger() {
      return new FakeLedger();
    }
  }
}
