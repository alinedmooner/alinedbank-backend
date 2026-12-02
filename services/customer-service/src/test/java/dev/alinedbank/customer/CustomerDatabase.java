package dev.alinedbank.customer;

import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * One PostgreSQL container with the customer service's database, shared by its integration tests.
 */
final class CustomerDatabase {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("customer");

  private CustomerDatabase() {}

  static synchronized void register(DynamicPropertyRegistry registry) {
    if (!POSTGRES.isRunning()) {
      POSTGRES.start();
    }
    POSTGRES
        .database("customer")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  static Connection asOwner() throws SQLException {
    ServiceDatabase customer = POSTGRES.database("customer");
    return DriverManager.getConnection(
        customer.jdbcUrl(), customer.ownerUser(), customer.ownerPassword());
  }

  static Connection asApp() throws SQLException {
    ServiceDatabase customer = POSTGRES.database("customer");
    return DriverManager.getConnection(
        customer.jdbcUrl(), customer.appUser(), customer.appPassword());
  }
}
