package dev.alinedbank.payment;

import dev.alinedbank.platform.testsupport.ServiceDatabase;
import dev.alinedbank.platform.testsupport.ServicePostgresContainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * One PostgreSQL container with the payment service's database, shared by its integration tests.
 */
final class PaymentDatabase {

  private static final ServicePostgresContainer POSTGRES =
      ServicePostgresContainer.forServices("payment");

  private PaymentDatabase() {}

  static synchronized void register(DynamicPropertyRegistry registry) {
    if (!POSTGRES.isRunning()) {
      POSTGRES.start();
    }
    POSTGRES
        .database("payment")
        .springProperties()
        .forEach((key, value) -> registry.add(key, () -> value));
  }

  static Connection asOwner() throws SQLException {
    ServiceDatabase payment = POSTGRES.database("payment");
    return DriverManager.getConnection(
        payment.jdbcUrl(), payment.ownerUser(), payment.ownerPassword());
  }

  static Connection asApp() throws SQLException {
    ServiceDatabase payment = POSTGRES.database("payment");
    return DriverManager.getConnection(payment.jdbcUrl(), payment.appUser(), payment.appPassword());
  }
}
