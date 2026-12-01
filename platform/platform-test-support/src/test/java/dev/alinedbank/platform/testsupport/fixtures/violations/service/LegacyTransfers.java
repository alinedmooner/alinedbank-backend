package dev.alinedbank.platform.testsupport.fixtures.violations.service;

import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Fixture that breaks the rules outside the domain: field injection, the system clock, an HTTP
 * error outside the web layer, and a transaction outside the application layer.
 */
public class LegacyTransfers {

  /** Field-injected clock. */
  @Autowired private Clock clock = Clock.systemUTC();

  /**
   * Transfers using the system clock.
   *
   * @return the current instant
   */
  @Transactional
  public Instant transfer() {
    if (clock.getZone() == null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    return Instant.now();
  }
}
