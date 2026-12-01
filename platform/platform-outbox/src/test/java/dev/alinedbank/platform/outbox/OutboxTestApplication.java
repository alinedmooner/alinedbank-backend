package dev.alinedbank.platform.outbox;

import dev.alinedbank.events.AccountOpenedTest;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** A service that publishes one kind of event, as the tests' stand-in for a real service. */
@SpringBootApplication
public class OutboxTestApplication {

  static final String TOPIC = "account.opened-test.v1";

  static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

  @Bean
  EventTopic accountOpened() {
    return EventTopic.of(TOPIC, AccountOpenedTest.class, 3);
  }

  @Bean
  TraceContext traceContext() {
    return () -> TRACEPARENT;
  }
}
