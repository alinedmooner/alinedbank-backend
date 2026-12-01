package dev.alinedbank.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Identifiers of new transactions are UUID version 7: their first 48 bits are the creation time in
 * milliseconds, so they sort by creation time and keep the journal's indexes compact. An account's
 * history pages through them in that order.
 */
class TimeOrderedIdsTest {

  @Test
  void areVersionSevenWithTheirCreationTimeFirst() {
    Instant now = Instant.parse("2026-12-01T09:00:00.123Z");
    TimeOrderedIds ids = new TimeOrderedIds(Clock.fixed(now, ZoneOffset.UTC));

    UUID id = ids.next();

    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
    assertThat(id.getMostSignificantBits() >>> 16).isEqualTo(now.toEpochMilli());
  }

  @Test
  void sortByCreationTimeAndNeverRepeat() {
    Instant start = Instant.parse("2026-12-01T09:00:00Z");
    List<UUID> created = new ArrayList<>();
    for (int millis = 0; millis < 50; millis++) {
      TimeOrderedIds ids =
          new TimeOrderedIds(Clock.fixed(start.plusMillis(millis), ZoneOffset.UTC));
      created.add(ids.next());
    }

    assertThat(created).isSortedAccordingTo(TimeOrderedIdsTest::unsigned);
    TimeOrderedIds sameMillisecond = new TimeOrderedIds(Clock.fixed(start, ZoneOffset.UTC));
    HashSet<UUID> distinct = new HashSet<>();
    for (int i = 0; i < 10_000; i++) {
      distinct.add(sameMillisecond.next());
    }
    assertThat(distinct).hasSize(10_000);
  }

  /** Compares as PostgreSQL does: byte by byte, unsigned. */
  private static int unsigned(UUID left, UUID right) {
    int high = Long.compareUnsigned(left.getMostSignificantBits(), right.getMostSignificantBits());
    return high != 0
        ? high
        : Long.compareUnsigned(left.getLeastSignificantBits(), right.getLeastSignificantBits());
  }
}
