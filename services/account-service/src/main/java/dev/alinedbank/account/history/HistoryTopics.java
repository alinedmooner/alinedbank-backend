package dev.alinedbank.account.history;

import dev.alinedbank.platform.messaging.ConsumedTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The topics the history consumes. */
@Configuration
class HistoryTopics {

  /** The ledger's entries on customer accounts. */
  static final String ENTRY_POSTED = "ledger.entry-posted.v1";

  /** Creates the configuration. */
  HistoryTopics() {}

  /**
   * Declares {@value #ENTRY_POSTED}, whose dead letters go to its {@code .dlt}.
   *
   * @return the topic
   */
  @Bean
  ConsumedTopic entryPosted() {
    return ConsumedTopic.of(ENTRY_POSTED);
  }
}
