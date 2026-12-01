package dev.alinedbank.platform.testsupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A clock that stands still until a test moves it, for code that takes an injected {@link Clock}.
 *
 * <p>Views created with {@link #withZone(ZoneId)} share the same current instant, so moving this
 * clock moves them too. Safe to use from several threads.
 */
public final class MutableClock extends Clock {

  /** The current instant, shared with every zoned view. */
  private final AtomicReference<Instant> now;

  /** The zone this view reports. */
  private final ZoneId zone;

  /**
   * Creates a view over a shared instant.
   *
   * @param now the shared current instant
   * @param zone the zone of this view
   */
  private MutableClock(AtomicReference<Instant> now, ZoneId zone) {
    this.now = now;
    this.zone = zone;
  }

  /**
   * Creates a clock stopped at an instant, in UTC.
   *
   * @param instant the starting instant
   * @return the clock
   */
  public static MutableClock at(Instant instant) {
    return new MutableClock(new AtomicReference<>(instant), ZoneOffset.UTC);
  }

  /**
   * Moves the clock forward.
   *
   * @param duration how far to move; must not be negative, use {@link #set(Instant)} to go back
   * @throws IllegalArgumentException if the duration is negative
   */
  public void advance(Duration duration) {
    if (duration.isNegative()) {
      throw new IllegalArgumentException("A clock only advances forward: " + duration);
    }
    now.updateAndGet(instant -> instant.plus(duration));
  }

  /**
   * Sets the current instant, forwards or backwards.
   *
   * @param instant the new current instant
   */
  public void set(Instant instant) {
    now.set(instant);
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public MutableClock withZone(ZoneId zone) {
    return new MutableClock(now, zone);
  }

  @Override
  public Instant instant() {
    return now.get();
  }
}
