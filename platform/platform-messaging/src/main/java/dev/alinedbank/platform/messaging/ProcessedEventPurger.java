package dev.alinedbank.platform.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Deletes markers older than the retention. The retention must be longer than any redelivery can be
 * late: longer than the topics' retention plus the time a replay from the dead-letter topic may
 * take. Several instances may purge at the same time: the delete is idempotent.
 */
public class ProcessedEventPurger {

  /** Logger of purges. */
  private static final Logger log = LoggerFactory.getLogger(ProcessedEventPurger.class);

  /** Deletes markers. */
  private final JdbcClient jdbc;

  /** How long markers are kept. */
  private final MessagingProperties properties;

  /**
   * Creates the purger.
   *
   * @param jdbc deletes markers
   * @param properties the retention
   */
  ProcessedEventPurger(JdbcClient jdbc, MessagingProperties properties) {
    this.jdbc = jdbc;
    this.properties = properties;
  }

  /**
   * Deletes the markers older than the retention, by the database clock that stamped them.
   *
   * @return how many markers were deleted
   */
  @Scheduled(
      fixedDelayString = "${alinedbank.messaging.purge-interval:PT6H}",
      initialDelayString = "PT5M")
  public int purge() {
    int deleted =
        jdbc.sql(
                "DELETE FROM processed_event"
                    + " WHERE processed_at < now() - make_interval(secs => :seconds)")
            .param("seconds", properties.processedRetention().toSeconds())
            .update();
    if (deleted > 0) {
      log.info(
          "Purged {} processed-event markers older than {}",
          deleted,
          properties.processedRetention());
    }
    return deleted;
  }
}
