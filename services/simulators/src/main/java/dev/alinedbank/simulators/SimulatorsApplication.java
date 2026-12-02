package dev.alinedbank.simulators;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Starts the simulators. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SimulatorsApplication {

  /** Creates the application configuration. */
  protected SimulatorsApplication() {}

  /**
   * Starts the simulators.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(SimulatorsApplication.class, args);
  }

  /**
   * The source of instants.
   *
   * @return the system clock in UTC
   */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
