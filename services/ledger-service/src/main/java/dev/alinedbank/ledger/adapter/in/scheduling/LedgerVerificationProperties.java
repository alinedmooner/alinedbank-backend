package dev.alinedbank.ledger.adapter.in.scheduling;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How often the ledger verifies itself.
 *
 * @param interval the pause between two verifications; each one reads the whole journal through
 *     {@code account_balance_drift}, so it is minutes rather than seconds
 */
@Validated
@ConfigurationProperties("ledger.verification")
public record LedgerVerificationProperties(@NotNull Duration interval) {}
