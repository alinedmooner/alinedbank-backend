/**
 * How every service consumes events from Kafka, applied by {@link
 * dev.alinedbank.platform.messaging.PlatformMessagingAutoConfiguration}.
 *
 * <p>Delivery is at least once, so every listener goes through {@link
 * dev.alinedbank.platform.messaging.IdempotentEvents#handle}, which records the event id in the
 * same transaction as the effect: a redelivered event finds its marker and changes nothing.
 *
 * <p>Values are consumed as raw bytes and decoded by the platform, so a failed record can be copied
 * to its dead-letter topic exactly as it arrived. Failures are classified by {@link
 * dev.alinedbank.platform.messaging.FailureClassifier}: a record that cannot be decoded goes to
 * {@code <topic>.dlt} at once, an unavailable database is retried until it recovers, and any other
 * failure is retried a few times before the record is dead-lettered. In every case the partition
 * keeps moving.
 */
@NullMarked
package dev.alinedbank.platform.messaging;

import org.jspecify.annotations.NullMarked;
