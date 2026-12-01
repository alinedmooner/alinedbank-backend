package dev.alinedbank.ledger.adapter.in.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.alinedbank.ledger.application.HoldOperations;
import dev.alinedbank.ledger.application.LedgerVerification;
import dev.alinedbank.ledger.application.LedgerVerification.VerificationReport;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The schedules: hold expiry runs batch after batch until fewer than a full batch were due, and the
 * verification publishes an unsound ledger as unclean gauges.
 */
class SchedulingTest {

  @Test
  void expiryRunsUntilAPartialBatch() {
    HoldOperations holds = mock(HoldOperations.class);
    when(holds.expireDue()).thenReturn(HoldOperations.EXPIRY_BATCH, 3);

    new HoldExpiryScheduling(holds, new HoldExpiryProperties(Duration.ofMinutes(1))).expireDue();

    verify(holds, times(2)).expireDue();
  }

  @Test
  void anUnsoundLedgerIsPublishedAsSuch() {
    LedgerVerification verification = mock(LedgerVerification.class);
    Currency eur = Currency.getInstance("EUR");
    when(verification.verify())
        .thenReturn(new VerificationReport(Map.of(eur, 7L), List.of(UUID.randomUUID())));
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    LedgerVerificationScheduling scheduling =
        new LedgerVerificationScheduling(
            verification, new LedgerVerificationProperties(Duration.ofMinutes(5)), meters);

    assertThat(scheduling.verify().isClean()).isFalse();

    assertThat(meters.get("ledger.imbalance").tag("currency", "EUR").gauge().value())
        .isEqualTo(7.0);
    assertThat(meters.get("ledger.balance.drift").gauge().value()).isEqualTo(1.0);
    assertThat(meters.get("ledger.verification.clean").gauge().value()).isZero();
  }
}
