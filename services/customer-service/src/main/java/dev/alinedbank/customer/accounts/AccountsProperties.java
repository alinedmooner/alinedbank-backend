package dev.alinedbank.customer.accounts;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where account-service is.
 *
 * @param baseUrl its internal base URL
 * @param registration the OAuth client registration whose token is sent ({@code accounts:open})
 */
@Validated
@ConfigurationProperties("customer.accounts")
public record AccountsProperties(@NotBlank String baseUrl, @NotBlank String registration) {}
