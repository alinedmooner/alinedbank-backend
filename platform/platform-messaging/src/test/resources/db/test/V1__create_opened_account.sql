-- Migration:   V1__create_opened_account.sql (test only)
-- Service:     the test application of platform-messaging
-- Purpose:     A table the test listener writes to, to observe how many times an effect ran.
-- Objects:     + table opened_account
-- Normal form: BCNF. Key: (account_id, applied_at).
-- Invariants:  none.
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new table).
-- Rollback:    forward only.

SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE opened_account (
    account_id text        NOT NULL,
    applied_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT opened_account_pkey PRIMARY KEY (account_id, applied_at)
);

COMMENT ON TABLE opened_account IS 'One row each time the test listener applied an event.';
COMMENT ON COLUMN opened_account.account_id IS 'Account of the event.';
COMMENT ON COLUMN opened_account.applied_at IS 'When the effect ran.';

GRANT SELECT, INSERT ON opened_account TO ${flyway:defaultSchema}_app;
