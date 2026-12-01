package dev.alinedbank.ledger;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Starts the ledger service. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class LedgerServiceApplication {

  /** Creates the application configuration. */
  LedgerServiceApplication() {}

  /**
   * Starts the service.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(LedgerServiceApplication.class, args);
  }

  /**
   * The clock every instant comes from, so tests can control time.
   *
   * @return the system clock in UTC
   */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
