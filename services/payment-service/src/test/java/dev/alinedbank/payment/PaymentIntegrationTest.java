package dev.alinedbank.payment;

import dev.alinedbank.payment.application.AccountDirectory;
import dev.alinedbank.payment.application.LedgerHolds;
import dev.alinedbank.payment.application.LedgerPostings;
import dev.alinedbank.payment.application.OneTimeCodeSender;
import dev.alinedbank.payment.domain.CreditedAccount;
import dev.alinedbank.payment.domain.OwnedAccount;
import dev.alinedbank.platform.error.DomainException;
import dev.alinedbank.platform.error.ErrorCategory;
import dev.alinedbank.platform.money.Money;
import dev.alinedbank.platform.testsupport.MutableClock;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
 * container, with account-service, the ledger and the SMS gateway in memory, and a clock the tests
 * move.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PaymentIntegrationTest.Doubles.class)
abstract class PaymentIntegrationTest {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    PaymentDatabase.register(registry);
  }

  /** The service's clock. */
  static final MutableClock CLOCK = MutableClock.at(Instant.parse("2026-12-01T10:00:00Z"));

  /** account-service's accounts, by number. */
  static final Map<String, CreditedAccount> ACCOUNTS = new ConcurrentHashMap<>();

  /** account-service's accounts with their owners, by id. */
  static final Map<UUID, OwnedAccount> OWNED = new ConcurrentHashMap<>();

  /** The keys of the deposits posted to the ledger, repeats included. */
  static final List<String> DEPOSITS = Collections.synchronizedList(new ArrayList<>());

  /** The keys of the holds placed in the ledger, repeats included. */
  static final List<String> HOLDS_PLACED = Collections.synchronizedList(new ArrayList<>());

  /** The captures, as {@code <hold> -> <counterparty>}, repeats included. */
  static final List<String> CAPTURES = Collections.synchronizedList(new ArrayList<>());

  /** The holds released, repeats included. */
  static final List<UUID> RELEASES = Collections.synchronizedList(new ArrayList<>());

  /** Ledger accounts the ledger refuses to credit, as if they were closed. */
  static final Set<UUID> CLOSED_LEDGER_ACCOUNTS = ConcurrentHashMap.newKeySet();

  /** The latest one-time code sent to each customer. */
  static final Map<UUID, String> CODES = new ConcurrentHashMap<>();

  /** Holds above this amount find no funds. */
  static final long AVAILABLE = 1_000_000;

  /**
   * The ledger's hold id for an idempotency key, as the fake ledger derives it.
   *
   * @param key the key
   * @return the hold
   */
  static UUID holdFor(String key) {
    return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
  }

  /** In-memory collaborators. */
  @TestConfiguration
  static class Doubles {

    @Bean
    @Primary
    Clock movableClock() {
      return CLOCK;
    }

    @Bean
    @Primary
    AccountDirectory inMemoryAccountDirectory() {
      return new AccountDirectory() {
        @Override
        public Optional<CreditedAccount> findByNumber(String identifier) {
          return Optional.ofNullable(ACCOUNTS.get(identifier));
        }

        @Override
        public Optional<OwnedAccount> findById(UUID accountId) {
          return Optional.ofNullable(OWNED.get(accountId));
        }
      };
    }

    @Bean
    @Primary
    LedgerPostings inMemoryLedgerPostings() {
      return (String key, Currency currency, UUID creditTo, Money amount, String externalRef) -> {
        DEPOSITS.add(key);
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
      };
    }

    @Bean
    @Primary
    LedgerHolds inMemoryLedgerHolds() {
      return new LedgerHolds() {
        @Override
        public UUID place(
            String key, UUID ledgerAccountId, Money amount, Instant expiresAt, String externalRef) {
          if (amount.amountMinor() > AVAILABLE) {
            throw new DomainException(
                ErrorCategory.UNPROCESSABLE, "insufficient_funds", "Not enough money");
          }
          HOLDS_PLACED.add(key);
          return holdFor(key);
        }

        @Override
        public void capture(UUID hold, String key, Money amount, UUID counterparty) {
          if (CLOSED_LEDGER_ACCOUNTS.contains(counterparty)) {
            throw new DomainException(
                ErrorCategory.CONFLICT, "account_not_open", "The account is not open");
          }
          CAPTURES.add(hold + " -> " + counterparty);
        }

        @Override
        public void release(UUID hold) {
          RELEASES.add(hold);
        }
      };
    }

    @Bean
    @Primary
    OneTimeCodeSender inMemoryCodeSender() {
      return (customer, code, amount, payeeName) -> CODES.put(customer, code);
    }
  }
}
