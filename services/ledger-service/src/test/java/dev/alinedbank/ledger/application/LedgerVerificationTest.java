package dev.alinedbank.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.alinedbank.ledger.application.LedgerVerification.VerificationReport;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The verification says the ledger is sound only when debits equal credits in every currency and no
 * stored balance disagrees with the journal or the holds.
 */
class LedgerVerificationTest {

  private static final Currency EUR = Currency.getInstance("EUR");
  private static final Currency MXN = Currency.getInstance("MXN");

  @Test
  void aBalancedLedgerWithoutDriftIsClean() {
    VerificationReport report =
        new LedgerVerification(integrity(Map.of(EUR, 0L, MXN, 0L), List.of())).verify();

    assertThat(report.isClean()).isTrue();
    assertThat(report.imbalanceByCurrency()).containsEntry(EUR, 0L).containsEntry(MXN, 0L);
  }

  @Test
  void anImbalanceOrADriftingAccountIsNot() {
    UUID drifting = UUID.randomUUID();

    assertThat(new LedgerVerification(integrity(Map.of(EUR, 5L), List.of())).verify().isClean())
        .isFalse();
    VerificationReport drift =
        new LedgerVerification(integrity(Map.of(EUR, 0L), List.of(drifting))).verify();
    assertThat(drift.isClean()).isFalse();
    assertThat(drift.driftingAccounts()).containsExactly(drifting);
  }

  private static LedgerIntegrity integrity(Map<Currency, Long> imbalance, List<UUID> drifting) {
    return new LedgerIntegrity() {
      @Override
      public Map<Currency, Long> imbalanceByCurrency() {
        return imbalance;
      }

      @Override
      public List<UUID> driftingAccounts(int limit) {
        return drifting;
      }
    };
  }
}
