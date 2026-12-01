-- Migration:   V0_1__create_outbox.sql (platform-outbox, shared by every service that publishes events)
-- Service:     any; runs in the service's own database and schema, before the service's V0001
-- Purpose:     Create the transactional outbox: events written in the same transaction as the change
--              they describe, read by Debezium from the write-ahead log and routed to Kafka.
-- Objects:     + table outbox, + index outbox_created_at, + publication <service>_outbox,
--              grants to <service>_app and <service>_cdc
-- Normal form: BCNF. Key: id (the event id). Every column depends on the key alone: an event has one
--              topic, one message key, one payload, one trace and one creation instant.
-- Invariants:  an event is written once and never changed: the app role may INSERT and DELETE (purge)
--              but not UPDATE; the cdc role may only SELECT. topic follows <domain>.<event>.v<N> and
--              traceparent follows W3C Trace Context (CHECK constraints).
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new table).
-- Rollback:    forward only; drop the publication, then the table, in a new migration.
-- Placeholder: ${flyway:defaultSchema} is the service's schema, which is also its name and the prefix
--              of its roles (see infra/postgres/create-service-database.sh).

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE outbox (
    id          uuid        NOT NULL,
    topic       text        NOT NULL,
    message_key text        NOT NULL,
    payload     bytea       NOT NULL,
    traceparent text,
    created_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT outbox_pkey PRIMARY KEY (id),
    CONSTRAINT outbox_topic_format CHECK (topic ~ '^[a-z][a-z0-9-]*(\.[a-z][a-z0-9-]*)*\.v[0-9]+$'),
    CONSTRAINT outbox_message_key_not_blank CHECK (length(message_key) > 0),
    CONSTRAINT outbox_payload_wire_format CHECK (get_byte(payload, 0) = 0 AND length(payload) > 5),
    CONSTRAINT outbox_traceparent_format CHECK (traceparent IS NULL OR traceparent ~ '^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$')
);

-- The purge deletes by age.
CREATE INDEX outbox_created_at ON outbox (created_at);

COMMENT ON TABLE outbox IS 'Events waiting to be streamed to Kafka by Debezium, written in the transaction of the change they describe. Purged after the retention.';
COMMENT ON COLUMN outbox.id IS 'Event id (the eventId field of the event); Kafka header id.';
COMMENT ON COLUMN outbox.topic IS 'Destination topic, <domain>.<event-kebab-case>.v<N>; Debezium routes by it.';
COMMENT ON COLUMN outbox.message_key IS 'Kafka message key: the aggregate id, so its events keep their order.';
COMMENT ON COLUMN outbox.payload IS 'The event in Schema Registry wire format: 0x00, 4-byte schema id, Avro binary.';
COMMENT ON COLUMN outbox.traceparent IS 'W3C Trace Context of the request that produced the event; Kafka header traceparent.';
COMMENT ON COLUMN outbox.created_at IS 'When the event was written, by the database clock; used by the purge.';

-- The service writes and purges events but never rewrites one. Debezium only reads.
GRANT SELECT, INSERT, DELETE ON outbox TO ${flyway:defaultSchema}_app;
GRANT SELECT ON outbox TO ${flyway:defaultSchema}_cdc;

-- Created by the table owner, so the cdc role needs no more than REPLICATION and SELECT.
CREATE PUBLICATION ${flyway:defaultSchema}_outbox FOR TABLE outbox;
