package dev.alinedbank.payment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Strong customer authentication of payments.
 *
 * @param codeKey the secret that binds one-time codes to payments, at least 32 characters
 * @param codeLifetime how long a code is accepted
 * @param maxAttempts wrong codes allowed before the payment is cancelled
 * @param holdMargin how long the ledger keeps the funds after the code expires
 */
@Validated
@ConfigurationProperties("payment.authorisation")
public record AuthorisationProperties(
    @NotNull @Size(min = 32) String codeKey,
    @NotNull Duration codeLifetime,
    @Positive int maxAttempts,
    @NotNull Duration holdMargin) {}
