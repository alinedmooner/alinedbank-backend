package dev.alinedbank.payment;

import dev.alinedbank.payment.application.AuthorisationPolicy;
import dev.alinedbank.payment.domain.OneTimeCodes;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.random.RandomGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Starts the payment service. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PaymentServiceApplication {

  /** Creates the application configuration. */
  PaymentServiceApplication() {}

  /**
   * Starts the service.
   *
   * @param args command-line arguments
   */
  public static void main(String[] args) {
    SpringApplication.run(PaymentServiceApplication.class, args);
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

  /**
   * Binds one-time codes to payments with the service's secret.
   *
   * @param properties the secret
   * @return the codes
   */
  @Bean
  OneTimeCodes oneTimeCodes(AuthorisationProperties properties) {
    return new OneTimeCodes(properties.codeKey().getBytes(StandardCharsets.UTF_8));
  }

  /**
   * How payments are authorised.
   *
   * @param properties the lifetimes and attempts
   * @return the policy
   */
  @Bean
  AuthorisationPolicy authorisationPolicy(AuthorisationProperties properties) {
    return new AuthorisationPolicy(
        properties.codeLifetime(), properties.maxAttempts(), properties.holdMargin());
  }

  /**
   * The source of one-time codes: unpredictable.
   *
   * @return a secure random generator
   */
  @Bean
  RandomGenerator codeRandomness() {
    return new SecureRandom();
  }
}
