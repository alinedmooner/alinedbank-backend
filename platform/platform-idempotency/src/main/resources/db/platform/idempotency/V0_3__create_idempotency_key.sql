-- Migration:   V0_3__create_idempotency_key.sql (platform-idempotency, shared by services with money-moving endpoints)
-- Service:     any; runs in the service's own database and schema, before the service's V0001
-- Purpose:     Remember each Idempotency-Key a caller used, the request it was used for and the response
--              it got, so repeats of one user intent get the first response instead of running again.
-- Objects:     + table idempotency_key, + table idempotent_response, + index idempotency_key_created_at,
--              grants to <service>_app
-- Normal form: BCNF. idempotency_key: key (scope, client_key); the request hash, method, path, creation and
--              lease depend on it alone. idempotent_response: key (scope, client_key), one response per key; it
--              exists only once the request completed, so "completed" is the existence of the row rather
--              than a status column, and no column of a completed key is ever null for that reason.
-- Invariants:  one claim per caller and key (primary key); at most one response per claim (primary key and
--              foreign key); stored responses are deterministic, 200 to 499 (CHECK); a response is never
--              rewritten: the app role has no UPDATE on idempotent_response and may only move the lease
--              (UPDATE of locked_until) on idempotency_key.
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new tables).
-- Rollback:    forward only; drop both tables in a new migration.
-- Placeholder: ${flyway:defaultSchema} is the service's schema, which is also the prefix of its roles.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE idempotency_key (
    scope        text        NOT NULL,
    client_key   uuid        NOT NULL,
    request_hash bytea       NOT NULL,
    http_method  text        NOT NULL,
    request_path text        NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    locked_until timestamptz NOT NULL,
    CONSTRAINT idempotency_key_pkey PRIMARY KEY (scope, client_key),
    CONSTRAINT idempotency_key_scope_not_blank CHECK (length(scope) > 0),
    CONSTRAINT idempotency_key_request_hash_sha256 CHECK (length(request_hash) = 32),
    CONSTRAINT idempotency_key_method_changes_state CHECK (http_method IN ('POST', 'PUT', 'PATCH', 'DELETE'))
);

-- The purge deletes by age.
CREATE INDEX idempotency_key_created_at ON idempotency_key (created_at);

CREATE TABLE idempotent_response (
    scope           text        NOT NULL,
    client_key      uuid        NOT NULL,
    -- An HTTP status bounded by a CHECK (200 to 499): it cannot outgrow smallint.
    -- squawk-ignore prefer-bigint-over-smallint
    status_code     smallint    NOT NULL,
    content_type    text,
    location_header text,
    body            bytea       NOT NULL,
    completed_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT idempotent_response_pkey PRIMARY KEY (scope, client_key),
    CONSTRAINT idempotent_response_key_fkey FOREIGN KEY (scope, client_key)
    REFERENCES idempotency_key (scope, client_key) ON DELETE CASCADE,
    CONSTRAINT idempotent_response_status_deterministic CHECK (status_code BETWEEN 200 AND 499)
);

COMMENT ON TABLE idempotency_key IS 'Idempotency-Key values claimed by callers, with the request each was used for; purged after the retention.';
COMMENT ON COLUMN idempotency_key.scope IS 'The caller the key belongs to (the token subject); keys of different callers never collide.';
COMMENT ON COLUMN idempotency_key.client_key IS 'The Idempotency-Key header, a UUID chosen by the client per user intent.';
COMMENT ON COLUMN idempotency_key.request_hash IS 'SHA-256 of the method, target and body; a repeat with another hash is refused (409 idempotency_key_reused).';
COMMENT ON COLUMN idempotency_key.http_method IS 'HTTP method of the request.';
COMMENT ON COLUMN idempotency_key.request_path IS 'Request path, for diagnosis.';
COMMENT ON COLUMN idempotency_key.created_at IS 'When the key was first claimed, by the database clock; used by the purge.';
COMMENT ON COLUMN idempotency_key.locked_until IS 'End of the lease of the request running with this key; after it, a repeat may take the key over.';

COMMENT ON TABLE idempotent_response IS 'The response given to the first request with a key, replayed to its repeats; exists only once that request completed.';
COMMENT ON COLUMN idempotent_response.scope IS 'The caller (part of the key of the claim).';
COMMENT ON COLUMN idempotent_response.client_key IS 'The Idempotency-Key (part of the key of the claim).';
COMMENT ON COLUMN idempotent_response.status_code IS 'HTTP status of the first response; server errors are never stored.';
COMMENT ON COLUMN idempotent_response.content_type IS 'Content-Type of the first response, if any.';
COMMENT ON COLUMN idempotent_response.location_header IS 'Location header of the first response, if any.';
COMMENT ON COLUMN idempotent_response.body IS 'Body bytes of the first response.';
COMMENT ON COLUMN idempotent_response.completed_at IS 'When the first request completed, by the database clock.';

-- Claims are inserted, their lease may move and they are purged; responses are written once.
GRANT SELECT, INSERT, DELETE ON idempotency_key TO ${flyway:defaultSchema}_app;
GRANT UPDATE (locked_until) ON idempotency_key TO ${flyway:defaultSchema}_app;
GRANT SELECT, INSERT, DELETE ON idempotent_response TO ${flyway:defaultSchema}_app;
