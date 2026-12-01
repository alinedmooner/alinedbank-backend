package dev.alinedbank.platform.messaging;

import dev.alinedbank.events.AccountOpenedTest;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.stereotype.Component;

/** A service that consumes one topic, as the tests' stand-in for a real service. */
@SpringBootApplication
public class MessagingTestApplication {

  static final String TOPIC = "account.opened-test.v1";

  /** The producer owns the source topic; the test creates it as the producer would. */
  @Bean
  NewTopic accountOpenedTopic() {
    return TopicBuilder.name(TOPIC).partitions(1).replicas(1).build();
  }

  /** The consumer declares what it consumes, so its dead-letter topic is created. */
  @Bean
  ConsumedTopic consumesAccountOpened() {
    return ConsumedTopic.of(TOPIC);
  }

  /** Records each opened account in a table, through the idempotent handler. */
  @Component
  static class OpenedAccounts {

    static final AtomicInteger TRANSIENT_FAILURES_LEFT = new AtomicInteger();

    private final IdempotentEvents events;
    private final JdbcClient jdbc;

    OpenedAccounts(IdempotentEvents events, JdbcClient jdbc) {
      this.events = events;
      this.jdbc = jdbc;
    }

    @KafkaListener(id = "opened-accounts", topics = TOPIC)
    void on(ConsumerRecord<String, byte[]> record) {
      events.handle("opened-accounts", record, AccountOpenedTest.class, this::apply);
    }

    private void apply(AccountOpenedTest event) {
      if (event.getAccountId().startsWith("always-fails")) {
        throw new IllegalStateException("a bug in the listener");
      }
      if (event.getAccountId().startsWith("flaky-db")
          && TRANSIENT_FAILURES_LEFT.getAndDecrement() > 0) {
        throw new TransientDataAccessResourceException("database restarting");
      }
      jdbc.sql("INSERT INTO opened_account (account_id) VALUES (?)")
          .param(event.getAccountId())
          .update();
    }
  }
}
