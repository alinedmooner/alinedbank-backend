package dev.alinedbank.ledger.adapter.out.persistence;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How the ledger uses its database.
 *
 * @param lockTimeout how long a posting waits for the accounts it touches before it fails with
 *     {@code ledger_busy}; short, so a busy account sheds load instead of piling up connections
 */
@Validated
@ConfigurationProperties("ledger.persistence")
public record PersistenceProperties(@NotNull Duration lockTimeout) {}
