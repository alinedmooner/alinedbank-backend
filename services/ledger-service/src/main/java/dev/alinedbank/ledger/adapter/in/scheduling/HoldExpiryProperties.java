package dev.alinedbank.ledger.adapter.in.scheduling;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How often due holds are expired.
 *
 * @param interval the pause between two runs; a due hold keeps its amount reserved for at most this
 *     long after its expiry
 */
@Validated
@ConfigurationProperties("ledger.holds.expiry")
public record HoldExpiryProperties(@NotNull Duration interval) {}
