/**
 * {@code Idempotency-Key} handling for money-moving endpoints, as the front-end's {@code
 * contracts/conventions.md} defines it, applied by {@link
 * dev.alinedbank.platform.idempotency.PlatformIdempotencyAutoConfiguration}.
 *
 * <p>An endpoint annotated with {@link dev.alinedbank.platform.idempotency.Idempotent} requires the
 * header. The first request with a key claims it and runs; its response is stored. A repeat with
 * the same payload gets the stored response with {@code Idempotent-Replayed: true}; the same key
 * with another payload is refused with 409 {@code idempotency_key_reused}; a repeat while the first
 * is still running gets 409 {@code idempotency_key_in_progress}. Keys belong to the caller.
 *
 * <p>This is the first of two levels: the effects themselves (ledger postings, holds) carry their
 * own idempotency keys derived from this one, so a crash between the effect and the stored response
 * cannot apply the effect twice.
 */
@NullMarked
package dev.alinedbank.platform.idempotency;

import org.jspecify.annotations.NullMarked;
