package dev.alinedbank.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Starts the BFF. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class GatewayApplication {

  /** Creates the application configuration. */
  protected GatewayApplication() {}

  /**
   * Starts the BFF.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(GatewayApplication.class, args);
  }
}
