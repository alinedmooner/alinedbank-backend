package dev.alinedbank.payment.adapter.out.accounts;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Where the services payment-service calls are.
 *
 * @param accountsUrl account-service's internal base URL
 * @param ledgerUrl the ledger's internal base URL
 * @param registration the OAuth client registration whose token is sent
 * @param smsUrl the SMS gateway's base URL, for one-time codes (locally, the simulators)
 */
@Validated
@ConfigurationProperties("payment.services")
public record ServicesProperties(
    @NotBlank String accountsUrl,
    @NotBlank String ledgerUrl,
    @NotBlank String registration,
    @NotBlank String smsUrl) {}
