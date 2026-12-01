package dev.alinedbank.account;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Starts the account service. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AccountServiceApplication {

  /** Creates the application configuration. */
  AccountServiceApplication() {}

  /**
   * Starts the service.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(AccountServiceApplication.class, args);
  }

  /**
   * The clock every instant and date comes from, so tests can control time.
   *
   * @return the system clock in UTC
   */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
