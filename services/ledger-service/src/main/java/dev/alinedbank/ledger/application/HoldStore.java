package dev.alinedbank.ledger.application;

import dev.alinedbank.ledger.domain.Hold;
import dev.alinedbank.ledger.domain.HoldStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Where holds and their resolutions are kept, never to be changed. */
public interface HoldStore {

  /**
   * Places a hold, unless its idempotency key is already used.
   *
   * @param hold an active hold
   * @return {@code true} if it was placed; {@code false} if its key already placed a hold
   */
  boolean place(Hold hold);

  /**
   * Finds a hold with its status.
   *
   * @param id its identifier
   * @return the hold, or empty if none has this identifier
   */
  Optional<Hold> find(UUID id);

  /**
   * Finds the hold placed under an idempotency key.
   *
   * @param idempotencyKey the key
   * @return the hold, or empty if the key was never used
   */
  Optional<Hold> findByIdempotencyKey(String idempotencyKey);

  /**
   * Records how a hold ended.
   *
   * @param holdId the hold
   * @param outcome captured, released or expired
   * @param captureTransactionId the capture transaction, for a capture
   */
  void resolve(UUID holdId, HoldStatus outcome, @Nullable UUID captureTransactionId);

  /**
   * Lists active holds whose expiry has passed, oldest expiry first.
   *
   * @param now the current instant
   * @param limit the most to return
   * @return their identifiers
   */
  List<UUID> dueForExpiry(Instant now, int limit);
}
