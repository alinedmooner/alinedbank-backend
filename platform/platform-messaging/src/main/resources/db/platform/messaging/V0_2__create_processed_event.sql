-- Migration:   V0_2__create_processed_event.sql (platform-messaging, shared by every service that consumes events)
-- Service:     any; runs in the service's own database and schema, before the service's V0001
-- Purpose:     Remember which events each consumer has applied, so redelivered events change nothing.
-- Objects:     + table processed_event, + index processed_event_processed_at, grants to <service>_app
-- Normal form: BCNF. Key: (consumer, event_id). topic and processed_at depend on the whole key: the
--              same event id is processed once per consumer, at one instant, from one topic.
-- Invariants:  an event is applied at most once per consumer: the marker is inserted in the same
--              transaction as the effect, and the primary key rejects a second one. Markers are never
--              rewritten: the app role may INSERT, SELECT and DELETE (purge) but not UPDATE.
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new table).
-- Rollback:    forward only; drop the table in a new migration.
-- Placeholder: ${flyway:defaultSchema} is the service's schema, which is also the prefix of its roles.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE processed_event (
    consumer     text        NOT NULL,
    event_id     uuid        NOT NULL,
    topic        text        NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT processed_event_pkey PRIMARY KEY (consumer, event_id),
    CONSTRAINT processed_event_consumer_format CHECK (consumer ~ '^[a-z][a-z0-9-]*$'),
    CONSTRAINT processed_event_topic_format CHECK (topic ~ '^[a-z][a-z0-9-]*(\.[a-z][a-z0-9-]*)*\.v[0-9]+$')
);

-- The purge deletes by age.
CREATE INDEX processed_event_processed_at ON processed_event (processed_at);

COMMENT ON TABLE processed_event IS 'Events each consumer has applied, written in the transaction of the effect; a second delivery finds its marker and changes nothing.';
COMMENT ON COLUMN processed_event.consumer IS 'Name of the consumer (one listener of the service), kebab case.';
COMMENT ON COLUMN processed_event.event_id IS 'eventId of the applied event.';
COMMENT ON COLUMN processed_event.topic IS 'Topic the event was read from.';
COMMENT ON COLUMN processed_event.processed_at IS 'When the effect was committed, by the database clock; used by the purge.';

-- The service records and purges markers but never rewrites one.
GRANT SELECT, INSERT, DELETE ON processed_event TO ${flyway:defaultSchema}_app;
