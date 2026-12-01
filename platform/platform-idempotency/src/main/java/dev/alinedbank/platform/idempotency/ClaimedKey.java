package dev.alinedbank.platform.idempotency;

import java.util.UUID;

/**
 * A key the current request claimed, kept as a request attribute until its response is stored.
 *
 * @param scope the caller the key belongs to
 * @param key the key
 */
record ClaimedKey(String scope, UUID key) {}
