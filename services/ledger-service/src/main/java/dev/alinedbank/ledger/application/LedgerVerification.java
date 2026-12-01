package dev.alinedbank.ledger.application;

import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks the whole ledger: debits equal credits in every currency, and every stored balance agrees
 * with the journal and the holds. The database already refuses anything else, so a finding means
 * something bypassed it, and calls for an investigation, not a fix in code.
 */
@Service
public class LedgerVerification {

  /** How many drifting accounts a report names at most. */
  static final int DRIFT_SAMPLE = 20;

  /** The ledger's stored state. */
  private final LedgerIntegrity integrity;

  /**
   * Creates the use case.
   *
   * @param integrity the ledger's stored state
   */
  LedgerVerification(LedgerIntegrity integrity) {
    this.integrity = integrity;
  }

  /**
   * Verifies the ledger. It reads in one snapshot, so concurrent postings do not make it disagree
   * with itself.
   *
   * @return what it found
   */
  @Transactional(
      readOnly = true,
      isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public VerificationReport verify() {
    return new VerificationReport(
        Map.copyOf(integrity.imbalanceByCurrency()),
        List.copyOf(integrity.driftingAccounts(DRIFT_SAMPLE)));
  }

  /**
   * What a verification found.
   *
   * @param imbalanceByCurrency debits minus credits per currency, in minor units; zero when sound
   * @param driftingAccounts accounts whose stored balance disagrees with the journal or the holds,
   *     at most {@value LedgerVerification#DRIFT_SAMPLE}
   */
  public record VerificationReport(
      Map<Currency, Long> imbalanceByCurrency, List<UUID> driftingAccounts) {

    /**
     * Tells whether the ledger is sound.
     *
     * @return {@code true} if every currency balances and no account drifts
     */
    public boolean isClean() {
      return driftingAccounts.isEmpty()
          && imbalanceByCurrency.values().stream().allMatch(imbalance -> imbalance == 0);
    }
  }
}
