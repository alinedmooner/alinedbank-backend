package dev.alinedbank.platform.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Deletes events older than the retention, so the outbox table stays small. Debezium reads events
 * from the write-ahead log within seconds; the retention only keeps them for inspection.
 *
 * <p>Several instances may purge at the same time: the delete is idempotent.
 */
public class OutboxPurger {

  /** Logger of purges. */
  private static final Logger log = LoggerFactory.getLogger(OutboxPurger.class);

  /** Deletes from the outbox table. */
  private final JdbcClient jdbc;

  /** How long events are kept. */
  private final OutboxProperties properties;

  /**
   * Creates the purger.
   *
   * @param jdbc deletes from the outbox table
   * @param properties the retention
   */
  OutboxPurger(JdbcClient jdbc, OutboxProperties properties) {
    this.jdbc = jdbc;
    this.properties = properties;
  }

  /**
   * Deletes the events older than the retention, measured with the database's clock, the same clock
   * that stamped them.
   *
   * @return how many events were deleted
   */
  @Scheduled(
      fixedDelayString = "${alinedbank.outbox.purge-interval:PT1H}",
      initialDelayString = "PT1M")
  public int purge() {
    int deleted =
        jdbc.sql("DELETE FROM outbox WHERE created_at < now() - make_interval(secs => :seconds)")
            .param("seconds", properties.retention().toSeconds())
            .update();
    if (deleted > 0) {
      log.info("Purged {} outbox events older than {}", deleted, properties.retention());
    }
    return deleted;
  }
}
