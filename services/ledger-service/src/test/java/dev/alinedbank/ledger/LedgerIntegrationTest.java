package dev.alinedbank.ledger;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of the ledger's integration tests. Every class shares one Spring context, with MockMvc,
 * against the one PostgreSQL container, so they reuse one application and one connection pool
 * instead of exhausting the database's connections. A posting waits up to 20 s for its accounts, so
 * the concurrency tests measure contention rather than time out.
 */
@SpringBootTest(properties = "ledger.persistence.lock-timeout=20s")
@AutoConfigureMockMvc
abstract class LedgerIntegrationTest {

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    LedgerDatabase.register(registry);
  }
}
