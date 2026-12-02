package dev.alinedbank.simulators.kyc;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How the KYC provider simulator reaches the bank.
 *
 * @param customerServiceUrl customer-service's internal base URL, where decisions are delivered
 * @param registration the OAuth client registration of the provider, with the scope {@code
 *     kyc:decide}
 * @param decisionDelay how long the provider "checks the documents" before deciding
 * @param publicUrl the simulators' address as browsers see it, for capture pages
 */
@Validated
@ConfigurationProperties("simulators.kyc")
public record KycProperties(
    @NotBlank String customerServiceUrl,
    @NotBlank String registration,
    @NotNull Duration decisionDelay,
    @NotBlank String publicUrl) {}
