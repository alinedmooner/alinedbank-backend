package dev.alinedbank.ledger.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Creates UUID version 7 identifiers (RFC 9562): 48 bits of Unix time in milliseconds, then a
 * 12-bit counter, then 62 random bits. They sort by creation time, so new rows land at the end of
 * the journal's indexes, and an account's history pages through them newest first.
 *
 * <p>Within one millisecond the counter increases, so identifiers from one instance never repeat
 * and keep their order. If the clock goes back, the last millisecond is reused. Identifiers from
 * different instances interleave within a millisecond, which only blurs the order of transactions
 * created at the same instant.
 */
@Component
public class TimeOrderedIds {

  /** Largest value of the 12-bit counter. */
  private static final int MAX_COUNTER = 0xFFF;

  /** The source of time. */
  private final Clock clock;

  /** The source of the random bits, unpredictable so identifiers cannot be guessed. */
  private final SecureRandom random = new SecureRandom();

  /** The millisecond of the last identifier. */
  private long lastMillis;

  /** The counter of the last identifier. */
  private int counter;

  /**
   * Creates the generator.
   *
   * @param clock the source of time
   */
  TimeOrderedIds(Clock clock) {
    this.clock = clock;
  }

  /**
   * Creates an identifier.
   *
   * @return a UUID version 7, later than every identifier this instance created before
   */
  public synchronized UUID next() {
    long millis = Math.max(clock.millis(), lastMillis);
    if (millis == lastMillis) {
      counter++;
      if (counter > MAX_COUNTER) {
        millis++;
        counter = random.nextInt(MAX_COUNTER / 2);
      }
    } else {
      // Start in the lower half, leaving room to count up within the millisecond.
      counter = random.nextInt(MAX_COUNTER / 2);
    }
    lastMillis = millis;
    long mostSignificant = (millis << 16) | 0x7000L | counter;
    long leastSignificant = (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
    return new UUID(mostSignificant, leastSignificant);
  }
}
