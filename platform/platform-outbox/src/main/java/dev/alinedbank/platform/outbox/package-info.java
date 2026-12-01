/**
 * The transactional outbox every service publishes its events through.
 *
 * <p>A service declares the topics it owns as {@link dev.alinedbank.platform.outbox.EventTopic}
 * beans and calls {@link dev.alinedbank.platform.outbox.Outbox#publish} inside the transaction that
 * makes the change. The event is stored in the service's {@code outbox} table in Schema Registry's
 * wire format; Debezium reads it from the write-ahead log and routes it to its topic. A change and
 * its event are therefore committed together or not at all, and services never write to Kafka from
 * a request.
 *
 * <p>Schema ids are resolved once at start-up, so publishing does not depend on Schema Registry
 * being reachable; a service whose schemas are not registered does not start.
 */
@NullMarked
package dev.alinedbank.platform.outbox;

import org.jspecify.annotations.NullMarked;
