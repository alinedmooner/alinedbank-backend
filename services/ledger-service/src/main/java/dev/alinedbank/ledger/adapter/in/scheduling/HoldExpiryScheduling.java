package dev.alinedbank.ledger.adapter.in.scheduling;

import dev.alinedbank.ledger.application.HoldOperations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Expires due holds at a fixed interval. Several instances may run it at once: each locks the
 * holds' accounts and resolves only holds that are still active, so every hold expires once.
 */
@Configuration
@EnableScheduling
class HoldExpiryScheduling implements SchedulingConfigurer {

  /** Where the runs are logged. */
  private static final Logger LOG = LoggerFactory.getLogger(HoldExpiryScheduling.class);

  /** The use case. */
  private final HoldOperations holds;

  /** The interval. */
  private final HoldExpiryProperties properties;

  /**
   * Creates the schedule.
   *
   * @param holds the use case
   * @param properties the interval
   */
  HoldExpiryScheduling(HoldOperations holds, HoldExpiryProperties properties) {
    this.holds = holds;
    this.properties = properties;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.addFixedDelayTask(this::expireDue, properties.interval());
  }

  /** Expires due holds, batch after batch, until fewer than a full batch were due. */
  void expireDue() {
    int expired;
    do {
      expired = holds.expireDue();
      if (expired > 0) {
        LOG.info("Expired {} holds", expired);
      }
    } while (expired == HoldOperations.EXPIRY_BATCH);
  }
}
