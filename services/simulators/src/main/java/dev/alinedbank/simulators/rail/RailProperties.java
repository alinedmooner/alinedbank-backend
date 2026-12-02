package dev.alinedbank.simulators.rail;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the rail delivers.
 *
 * @param paymentServiceUrl payment-service's internal base URL
 * @param registration the OAuth client registration of the rail, with the scope {@code
 *     rail:inbound}
 */
@Validated
@ConfigurationProperties("simulators.rail")
public record RailProperties(@NotBlank String paymentServiceUrl, @NotBlank String registration) {}
