-- Migration:   V0005__create_account_hold.sql
-- Service:     ledger-service (database ledger, schema ledger)
-- Purpose:     Holds: amounts reserved on an account's available balance until they are captured, released
--              or expire, such as a card authorisation. Adds the HOLD_CAPTURE transaction type.
-- Objects:     + row HOLD_CAPTURE in transaction_type, + table account_hold, + table account_hold_resolution,
--              + indexes account_hold_account_id, account_hold_expires_at, + function
--              account_hold_check_resolution(uuid), + trigger functions account_hold_apply_to_balance(),
--              account_hold_resolution_apply_to_balance() (both SECURITY DEFINER),
--              account_hold_resolution_checked(), account_hold_refuse_change(), + triggers
--              account_hold_apply_to_balance, account_hold_resolution_apply_to_balance,
--              account_hold_append_only, account_hold_resolution_append_only, + constraint trigger
--              account_hold_resolution_checked (deferred), ~ view account_balance_drift (adds the held amount
--              and the active holds), grants to ledger_app
-- Normal form: BCNF. account_hold: keys id and idempotency_key -> account_id, amount_minor, external_ref,
--              placed_at, expires_at; its currency is its account's and is not stored.
--              account_hold_resolution: key hold_id -> outcome, capture_transaction_id, resolved_at; a hold is
--              active exactly when it has no resolution, so there is no status column to keep in step.
--              account_balance.held_minor stays the documented derivation of V0004, now from active holds.
-- Invariants:  amounts are positive and a hold expires after it is placed (CHECK). A hold is resolved once
--              (primary key), as CAPTURED, RELEASED or EXPIRED (CHECK), and has a capture transaction if and
--              only if it was captured (CHECK); a transaction captures at most one hold (unique key). At
--              commit, a capture is a HOLD_CAPTURE transaction that debits the hold's account by more than
--              zero and at most the held amount (deferred constraint trigger). held_minor equals the sum of
--              active holds, written only by SECURITY DEFINER triggers, and the funds check of V0004 refuses
--              a hold the customer cannot afford. Holds and resolutions are never changed or deleted: the
--              service may only SELECT and INSERT, without resolved_at, and statement triggers refuse UPDATE,
--              DELETE and TRUNCATE to every role.
-- Locks:       none on existing tables beyond the instant needed to replace the view.
-- Phase:       expand.
-- Compatible with the previous application version: yes (new tables, a new type, new view columns at the end).
-- Rollback:    forward only; drop the new objects and restore the view in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

INSERT INTO transaction_type (code, description) VALUES
('HOLD_CAPTURE', 'Capture of a hold, such as a card payment: debits the held account');

CREATE TABLE account_hold (
    id              uuid        NOT NULL,
    idempotency_key text        NOT NULL,
    account_id      uuid        NOT NULL,
    amount_minor    bigint      NOT NULL,
    external_ref    text,
    placed_at       timestamptz NOT NULL,
    expires_at      timestamptz NOT NULL,
    CONSTRAINT account_hold_pkey PRIMARY KEY (id),
    CONSTRAINT account_hold_idempotency_key_key UNIQUE (idempotency_key),
    CONSTRAINT account_hold_account_fkey FOREIGN KEY (account_id) REFERENCES ledger_account (id),
    CONSTRAINT account_hold_idempotency_key_not_blank CHECK (btrim(idempotency_key) <> ''),
    CONSTRAINT account_hold_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT account_hold_expires_after_placed CHECK (expires_at > placed_at)
);

-- Supports the foreign key to ledger_account.
CREATE INDEX account_hold_account_id ON account_hold (account_id);
-- Supports the search for holds due to expire.
CREATE INDEX account_hold_expires_at ON account_hold (expires_at);

CREATE TABLE account_hold_resolution (
    hold_id                uuid        NOT NULL,
    outcome                text        NOT NULL,
    capture_transaction_id uuid,
    resolved_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT account_hold_resolution_pkey PRIMARY KEY (hold_id),
    CONSTRAINT account_hold_resolution_hold_fkey FOREIGN KEY (hold_id) REFERENCES account_hold (id),
    CONSTRAINT account_hold_resolution_capture_fkey FOREIGN KEY (capture_transaction_id)
    REFERENCES journal_transaction (id),
    CONSTRAINT account_hold_resolution_capture_key UNIQUE (capture_transaction_id),
    CONSTRAINT account_hold_resolution_outcome_known CHECK (outcome IN ('CAPTURED', 'RELEASED', 'EXPIRED')),
    CONSTRAINT account_hold_resolution_captured_iff_transaction
    CHECK ((outcome = 'CAPTURED') = (capture_transaction_id IS NOT NULL))
);

CREATE FUNCTION account_hold_check_resolution(resolved_hold uuid) RETURNS void
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
DECLARE
    captured_by  uuid;
    capture_type text;
    held_account uuid;
    held_amount  bigint;
    debited      numeric;
BEGIN
    SELECT r.capture_transaction_id, h.account_id, h.amount_minor
    INTO captured_by, held_account, held_amount
    FROM account_hold_resolution AS r
    INNER JOIN account_hold AS h ON r.hold_id = h.id
    WHERE r.hold_id = resolved_hold;
    IF captured_by IS NULL THEN
        RETURN;
    END IF;

    SELECT t.type_code INTO capture_type FROM journal_transaction AS t WHERE t.id = captured_by;
    SELECT coalesce(sum(e.amount_minor), 0) INTO debited
    FROM journal_entry AS e
    WHERE e.transaction_id = captured_by AND e.account_id = held_account AND e.side = 'D';
    IF capture_type <> 'HOLD_CAPTURE' OR debited <= 0 OR debited > held_amount THEN
        RAISE EXCEPTION 'Transaction % does not capture hold %: a capture is a HOLD_CAPTURE debiting the held account by at most %',
            captured_by, resolved_hold, held_amount
            USING ERRCODE = 'check_violation';
    END IF;
END
$$;

CREATE FUNCTION account_hold_apply_to_balance() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    UPDATE account_balance SET held_minor = held_minor + NEW.amount_minor WHERE account_id = NEW.account_id;
    RETURN NULL;
END
$$;

CREATE FUNCTION account_hold_resolution_apply_to_balance() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    UPDATE account_balance AS b
    SET held_minor = b.held_minor - h.amount_minor
    FROM account_hold AS h
    WHERE h.id = NEW.hold_id AND b.account_id = h.account_id;
    RETURN NULL;
END
$$;

CREATE FUNCTION account_hold_resolution_checked() RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    PERFORM account_hold_check_resolution(NEW.hold_id);
    RETURN NULL;
END
$$;

CREATE FUNCTION account_hold_refuse_change() RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Holds are append-only: % on % is refused', tg_op, tg_table_name
        USING ERRCODE = 'restrict_violation', HINT = 'Resolve the hold instead.';
END
$$;

CREATE TRIGGER account_hold_apply_to_balance
AFTER INSERT ON account_hold
FOR EACH ROW EXECUTE FUNCTION account_hold_apply_to_balance();

CREATE TRIGGER account_hold_resolution_apply_to_balance
AFTER INSERT ON account_hold_resolution
FOR EACH ROW EXECUTE FUNCTION account_hold_resolution_apply_to_balance();

-- Deferred to the commit, when the capture transaction and its entries have been written.
CREATE CONSTRAINT TRIGGER account_hold_resolution_checked
AFTER INSERT ON account_hold_resolution
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION account_hold_resolution_checked();

CREATE TRIGGER account_hold_append_only
BEFORE UPDATE OR DELETE OR TRUNCATE ON account_hold
FOR EACH STATEMENT EXECUTE FUNCTION account_hold_refuse_change();

CREATE TRIGGER account_hold_resolution_append_only
BEFORE UPDATE OR DELETE OR TRUNCATE ON account_hold_resolution
FOR EACH STATEMENT EXECUTE FUNCTION account_hold_refuse_change();

CREATE OR REPLACE VIEW account_balance_drift AS
WITH journal_totals AS (
    SELECT
        e.account_id,
        sum(e.amount_minor) FILTER (WHERE e.side = 'D') AS debits_minor,
        sum(e.amount_minor) FILTER (WHERE e.side = 'C') AS credits_minor
    FROM journal_entry AS e
    GROUP BY e.account_id
),

active_holds AS (
    SELECT
        h.account_id,
        sum(h.amount_minor) AS held_minor
    FROM account_hold AS h
    WHERE
        NOT EXISTS (
            SELECT 1 FROM account_hold_resolution AS r
            WHERE r.hold_id = h.id
        )
    GROUP BY h.account_id
)

-- CREATE OR REPLACE VIEW keeps the existing columns in place and adds new ones at the end.
SELECT -- noqa: ST06
    b.account_id,
    b.posted_debits_minor,
    b.posted_credits_minor,
    coalesce(j.debits_minor, 0) AS journal_debits_minor,
    coalesce(j.credits_minor, 0) AS journal_credits_minor,
    b.held_minor,
    coalesce(a.held_minor, 0) AS active_holds_minor
FROM account_balance AS b
LEFT JOIN journal_totals AS j ON b.account_id = j.account_id
LEFT JOIN active_holds AS a ON b.account_id = a.account_id
WHERE
    b.posted_debits_minor <> coalesce(j.debits_minor, 0)
    OR b.posted_credits_minor <> coalesce(j.credits_minor, 0)
    OR b.held_minor <> coalesce(a.held_minor, 0);

COMMENT ON TABLE account_hold IS 'Amounts reserved on an account until captured, released or expired. Append-only; active while it has no resolution.';
COMMENT ON COLUMN account_hold.id IS 'Identifier of the hold.';
COMMENT ON COLUMN account_hold.idempotency_key IS 'Key derived from the cause of the hold, such as card:{authorisation}:hold; a retry records nothing new.';
COMMENT ON COLUMN account_hold.account_id IS 'The ledger account whose available balance is reserved; its currency is the amount''s.';
COMMENT ON COLUMN account_hold.amount_minor IS 'Amount reserved, in minor units of the account''s currency; always positive.';
COMMENT ON COLUMN account_hold.external_ref IS 'Reference outside the ledger, such as a card authorisation id, if any; copied to the capture transaction.';
COMMENT ON COLUMN account_hold.placed_at IS 'When the hold was placed, by the service''s clock.';
COMMENT ON COLUMN account_hold.expires_at IS 'When an unresolved hold expires and gives its amount back.';

COMMENT ON TABLE account_hold_resolution IS 'How and when each hold ended. At most one per hold. Append-only.';
COMMENT ON COLUMN account_hold_resolution.hold_id IS 'The hold.';
COMMENT ON COLUMN account_hold_resolution.outcome IS 'CAPTURED, RELEASED or EXPIRED.';
COMMENT ON COLUMN account_hold_resolution.capture_transaction_id IS 'For CAPTURED, the HOLD_CAPTURE transaction that debited the account.';
COMMENT ON COLUMN account_hold_resolution.resolved_at IS 'When the hold was resolved, by the database clock; the service cannot set it.';

COMMENT ON COLUMN account_balance_drift.held_minor IS 'Stored held amount.';
COMMENT ON COLUMN account_balance_drift.active_holds_minor IS 'Held amount computed from the active holds.';

COMMENT ON FUNCTION account_hold_check_resolution(uuid) IS 'Raises check_violation unless a captured hold''s capture is a HOLD_CAPTURE transaction debiting the held account by more than zero and at most the held amount.';
COMMENT ON FUNCTION account_hold_apply_to_balance() IS 'Trigger function (SECURITY DEFINER): adds a new hold to its account''s held amount.';
COMMENT ON FUNCTION account_hold_resolution_apply_to_balance() IS 'Trigger function (SECURITY DEFINER): gives a resolved hold''s amount back.';
COMMENT ON FUNCTION account_hold_resolution_checked() IS 'Trigger function: checks a new resolution at commit.';
COMMENT ON FUNCTION account_hold_refuse_change() IS 'Trigger function: refuses UPDATE, DELETE and TRUNCATE on holds with restrict_violation.';
COMMENT ON TRIGGER account_hold_apply_to_balance ON account_hold IS 'Keeps account_balance.held_minor equal to the active holds.';
COMMENT ON TRIGGER account_hold_append_only ON account_hold IS 'Refuses UPDATE, DELETE and TRUNCATE to every role, the owner included.';
COMMENT ON TRIGGER account_hold_resolution_apply_to_balance ON account_hold_resolution IS 'Keeps account_balance.held_minor equal to the active holds.';
COMMENT ON TRIGGER account_hold_resolution_checked ON account_hold_resolution IS 'At commit, refuses a capture that is not a HOLD_CAPTURE within the held amount.';
COMMENT ON TRIGGER account_hold_resolution_append_only ON account_hold_resolution IS 'Refuses UPDATE, DELETE and TRUNCATE to every role, the owner included.';

-- The service places and resolves holds; the triggers above keep the balances.
GRANT SELECT ON account_hold, account_hold_resolution TO ledger_app;
GRANT INSERT (id, idempotency_key, account_id, amount_minor, external_ref, placed_at, expires_at)
ON account_hold TO ledger_app;
GRANT INSERT (hold_id, outcome, capture_transaction_id) ON account_hold_resolution TO ledger_app;
REVOKE EXECUTE ON FUNCTION account_hold_check_resolution(uuid) FROM public;
GRANT EXECUTE ON FUNCTION account_hold_check_resolution(uuid) TO ledger_app;
