package dev.alinedbank.ledger.adapter.out.messaging;

import dev.alinedbank.events.EntryPosted;
import dev.alinedbank.platform.outbox.EventTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The topics the ledger owns. */
@Configuration
class LedgerTopics {

  /** Entries on customer accounts, keyed by account. */
  static final String ENTRY_POSTED = "ledger.entry-posted.v1";

  /** Creates the configuration. */
  LedgerTopics() {}

  /**
   * Declares {@value #ENTRY_POSTED}. Six partitions spread the accounts; one account's entries stay
   * in one partition, in order.
   *
   * @return the topic
   */
  @Bean
  EventTopic entryPosted() {
    return EventTopic.of(ENTRY_POSTED, EntryPosted.class, 6);
  }
}
