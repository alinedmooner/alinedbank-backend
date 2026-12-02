package dev.alinedbank.customer.kyc;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the KYC provider is.
 *
 * @param baseUrl its base URL (locally, the simulators)
 */
@Validated
@ConfigurationProperties("customer.kyc")
public record KycProperties(@NotBlank String baseUrl) {}
