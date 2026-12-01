package dev.alinedbank.ledger.adapter.in.scheduling;

import dev.alinedbank.ledger.application.LedgerVerification;
import dev.alinedbank.ledger.application.LedgerVerification.VerificationReport;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Currency;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Verifies the ledger every {@code ledger.verification.interval} and publishes the result as
 * gauges.
 *
 * <ul>
 *   <li>{@code ledger.imbalance{currency}}: debits minus credits, in minor units; alert on anything
 *       but zero.
 *   <li>{@code ledger.balance.drift}: accounts whose stored balance disagrees with the journal or
 *       the holds; alert on anything but zero.
 *   <li>{@code ledger.verification.clean}: 1 after a clean verification, 0 otherwise, -1 before the
 *       first.
 * </ul>
 */
@Configuration
public class LedgerVerificationScheduling implements SchedulingConfigurer {

  /** Where findings are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(LedgerVerificationScheduling.class);

  /** The use case. */
  private final LedgerVerification verification;

  /** The interval. */
  private final LedgerVerificationProperties properties;

  /** Where the gauges are registered. */
  private final MeterRegistry meters;

  /** The imbalance per currency, read by its gauge. */
  private final Map<Currency, AtomicLong> imbalance = new ConcurrentHashMap<>();

  /** The number of drifting accounts, read by its gauge. */
  private final AtomicLong drift = new AtomicLong();

  /** Whether the last verification was clean, read by its gauge. */
  private final AtomicLong clean = new AtomicLong(-1);

  /**
   * Creates the schedule and registers the gauges that do not depend on a currency.
   *
   * @param verification the use case
   * @param properties the interval
   * @param meters where the gauges are registered
   */
  LedgerVerificationScheduling(
      LedgerVerification verification,
      LedgerVerificationProperties properties,
      MeterRegistry meters) {
    this.verification = verification;
    this.properties = properties;
    this.meters = meters;
    Gauge.builder("ledger.balance.drift", drift, AtomicLong::get)
        .description("Accounts whose stored balance disagrees with the journal or the holds")
        .register(meters);
    Gauge.builder("ledger.verification.clean", clean, AtomicLong::get)
        .description("1 after a clean verification, 0 otherwise, -1 before the first")
        .register(meters);
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.addFixedDelayTask(this::verify, properties.interval());
  }

  /**
   * Verifies the ledger now and publishes the result.
   *
   * @return what the verification found
   */
  public VerificationReport verify() {
    VerificationReport report = verification.verify();
    report.imbalanceByCurrency().forEach((currency, value) -> gaugeOf(currency).set(value));
    drift.set(report.driftingAccounts().size());
    clean.set(report.isClean() ? 1 : 0);
    if (!report.isClean()) {
      LOG.error(
          "The ledger is not sound: imbalance {} and drifting accounts {}",
          report.imbalanceByCurrency(),
          report.driftingAccounts());
    }
    return report;
  }

  /**
   * Returns the imbalance gauge of a currency, registering it the first time.
   *
   * @param currency the currency
   * @return its value holder
   */
  private AtomicLong gaugeOf(Currency currency) {
    return imbalance.computeIfAbsent(
        currency,
        code -> {
          AtomicLong value = new AtomicLong();
          Gauge.builder("ledger.imbalance", value, AtomicLong::get)
              .description("Posted debits minus posted credits, in minor units; zero when sound")
              .tag("currency", code.getCurrencyCode())
              .register(meters);
          return value;
        });
  }
}
