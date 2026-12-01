package dev.alinedbank.platform.testsupport.fixtures.clean.application;

import dev.alinedbank.platform.testsupport.fixtures.clean.domain.Balance;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Application-layer fixture: constructor injection, an injected clock, a transaction. */
@Service
public class OpenAccount {

  /** Source of the current time. */
  private final Clock clock;

  /**
   * Creates the use case.
   *
   * @param clock source of the current time
   */
  OpenAccount(Clock clock) {
    this.clock = clock;
  }

  /**
   * Opens an account.
   *
   * @return the opening instant
   */
  @Transactional
  public Instant open() {
    new Balance(0);
    return Instant.now(clock);
  }
}
