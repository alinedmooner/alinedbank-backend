package dev.alinedbank.account.ledger;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the ledger is.
 *
 * @param baseUrl the ledger's internal base URL, for example {@code http://ledger-service:8080}
 * @param registration the OAuth client registration whose token is sent, with the scopes {@code
 *     ledger:read} and {@code ledger:accounts}
 */
@Validated
@ConfigurationProperties("account.ledger")
public record LedgerProperties(@NotBlank String baseUrl, @NotBlank String registration) {}
