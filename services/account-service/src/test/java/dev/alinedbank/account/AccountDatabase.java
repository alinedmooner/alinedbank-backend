package dev.alinedbank.account;

import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * One PostgreSQL container with the account service's database, shared by every integration test.
 */
final class AccountDatabase {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("account");

  private AccountDatabase() {}

  /** Starts the container once and points the application and Flyway at it. */
  static synchronized void register(DynamicPropertyRegistry registry) {
    if (!POSTGRES.isRunning()) {
      POSTGRES.start();
    }
    POSTGRES
        .database("account")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  static Connection asOwner() throws SQLException {
    ServiceDatabase account = POSTGRES.database("account");
    return DriverManager.getConnection(
        account.jdbcUrl(), account.ownerUser(), account.ownerPassword());
  }

  static Connection asApp() throws SQLException {
    ServiceDatabase account = POSTGRES.database("account");
    return DriverManager.getConnection(account.jdbcUrl(), account.appUser(), account.appPassword());
  }
}
