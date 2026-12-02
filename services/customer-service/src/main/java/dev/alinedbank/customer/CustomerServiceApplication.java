package dev.alinedbank.customer;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Starts the customer service. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CustomerServiceApplication {

  /** Creates the application configuration. */
  CustomerServiceApplication() {}

  /**
   * Starts the service.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(CustomerServiceApplication.class, args);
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
