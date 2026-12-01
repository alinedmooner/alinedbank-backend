package dev.alinedbank.platform.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;

/** Deletes keys, and their stored responses, older than the retention. */
public class IdempotencyPurger {

  /** Logger of purges. */
  private static final Logger log = LoggerFactory.getLogger(IdempotencyPurger.class);

  /** Deletes keys. */
  private final JdbcClient jdbc;

  /** How long keys are kept. */
  private final IdempotencyProperties properties;

  /**
   * Creates the purger.
   *
   * @param jdbc deletes keys
   * @param properties the retention
   */
  IdempotencyPurger(JdbcClient jdbc, IdempotencyProperties properties) {
    this.jdbc = jdbc;
    this.properties = properties;
  }

  /**
   * Deletes keys older than the retention; their responses go with them (foreign key cascade).
   *
   * @return how many keys were deleted
   */
  @Scheduled(
      fixedDelayString = "${alinedbank.idempotency.purge-interval:PT1H}",
      initialDelayString = "PT5M")
  public int purge() {
    int deleted =
        jdbc.sql(
                "DELETE FROM idempotency_key"
                    + " WHERE created_at < now() - make_interval(secs => :seconds)")
            .param("seconds", properties.retention().toSeconds())
            .update();
    if (deleted > 0) {
      log.info("Purged {} idempotency keys older than {}", deleted, properties.retention());
    }
    return deleted;
  }
}
