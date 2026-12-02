package dev.alinedbank.gateway;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How the BFF signs customers in and keeps their sessions.
 *
 * @param idleTimeout inactivity after which the session ends; the front-end is told the same value
 *     and signs the customer out first
 * @param oidc the identity provider's details the client registration does not carry
 * @param customerServiceUrl customer-service's base URL, asked who a customer is for their session
 */
@Validated
@ConfigurationProperties("gateway")
public record GatewayProperties(
    @NotNull Duration idleTimeout, @NotNull @Valid Oidc oidc, @NotBlank String customerServiceUrl) {

  /**
   * The identity provider (Keycloak).
   *
   * @param issuer the issuer every ID token must name, as browsers see Keycloak
   * @param endSessionUri where the BFF ends the customer's Keycloak session when they sign out
   */
  public record Oidc(@NotBlank String issuer, @NotBlank String endSessionUri) {}
}
