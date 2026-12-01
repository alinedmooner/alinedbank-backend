package dev.alinedbank.ledger;

import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.springframework.test.context.DynamicPropertyRegistry;

/** One PostgreSQL container with the ledger's database, shared by every integration test. */
final class LedgerDatabase {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("ledger");

  private LedgerDatabase() {}

  /** Starts the container once and points the application and Flyway at it. */
  static synchronized void register(DynamicPropertyRegistry registry) {
    if (!POSTGRES.isRunning()) {
      POSTGRES.start();
    }
    POSTGRES
        .database("ledger")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  static ServiceDatabase database() {
    return POSTGRES.database("ledger");
  }

  static Connection asOwner() throws SQLException {
    ServiceDatabase ledger = database();
    return DriverManager.getConnection(
        ledger.jdbcUrl(), ledger.ownerUser(), ledger.ownerPassword());
  }

  static Connection asApp() throws SQLException {
    ServiceDatabase ledger = database();
    return DriverManager.getConnection(ledger.jdbcUrl(), ledger.appUser(), ledger.appPassword());
  }
}
