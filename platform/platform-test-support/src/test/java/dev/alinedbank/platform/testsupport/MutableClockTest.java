package dev.alinedbank.platform.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MutableClockTest {

  private static final Instant START = Instant.parse("2026-12-01T09:00:00Z");

  @Test
  void standsStillUntilMoved() {
    MutableClock clock = MutableClock.at(START);

    Instant first = clock.instant();
    Instant second = clock.instant();

    assertThat(first).isEqualTo(START);
    assertThat(second).isEqualTo(first);
    assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);
  }

  @Test
  void movesForwardAndCanBeSet() {
    MutableClock clock = MutableClock.at(START);

    clock.advance(Duration.ofMinutes(5));
    assertThat(clock.instant()).isEqualTo(START.plusSeconds(300));

    clock.set(START.minusSeconds(60));
    assertThat(clock.millis()).isEqualTo(START.minusSeconds(60).toEpochMilli());
  }

  @Test
  void refusesToGoBackwardsWithAdvance() {
    MutableClock clock = MutableClock.at(START);

    assertThatThrownBy(() -> clock.advance(Duration.ofSeconds(-1)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void sharesItsTimeWithZonedViews() {
    MutableClock clock = MutableClock.at(START);
    var madrid = clock.withZone(ZoneId.of("Europe/Madrid"));

    clock.advance(Duration.ofHours(1));

    assertThat(madrid.instant()).isEqualTo(START.plusSeconds(3600));
    assertThat(madrid.getZone()).isEqualTo(ZoneId.of("Europe/Madrid"));
  }
}
