package dev.alinedbank.payment;

import dev.alinedbank.payment.application.AccountDirectory;
import dev.alinedbank.payment.application.LedgerPostings;
import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.platform.money.Money;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of payment-service's integration tests: one Spring context against the one PostgreSQL
 * container, with account-service and the ledger in memory.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PaymentIntegrationTest.Doubles.class)
abstract class PaymentIntegrationTest {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    PaymentDatabase.register(registry);
  }

  /** account-service's accounts, by number. */
  static final Map<String, CreditedAccount> ACCOUNTS = new ConcurrentHashMap<>();

  /** The keys of the deposits posted to the ledger, repeats included. */
  static final List<String> DEPOSITS = Collections.synchronizedList(new ArrayList<>());

  /** In-memory account-service and ledger. */
  @TestConfiguration
  static class Doubles {

    @Bean
    @Primary
    AccountDirectory inMemoryAccountDirectory() {
      return identifier -> Optional.ofNullable(ACCOUNTS.get(identifier));
    }

    @Bean
    @Primary
    LedgerPostings inMemoryLedgerPostings() {
      return (String key, Currency currency, UUID creditTo, Money amount, String externalRef) -> {
        DEPOSITS.add(key);
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
      };
    }
  }
}
