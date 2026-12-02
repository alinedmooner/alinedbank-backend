-- Migration:   V0003__create_movement.sql
-- Service:     account-service (database account, schema account)
-- Purpose:     Project the ledger's entries on customer accounts into the customer's movements, and give
--              each market the time zone its customers' dates are read in.
-- Objects:     ~ market (+ column time_zone), + table movement_description and its rows, + table movement,
--              + indexes movement_account_booked, movement_reversed, grants to account_app
-- Normal form: BCNF. market: code -> time_zone as well. movement_description: transaction_type ->
--              description. movement: key (account_id, transaction_id, line_number) -> every other column, as
--              the ledger published it. A movement's currency follows from its account's product, its
--              description from its transaction type, and its status from whether a reversal of it exists:
--              none is stored. The ledger's events carry the balance after the transaction, which is kept as
--              a fact of the event.
-- Invariants:  one movement per ledger entry (primary key), so a repeated event changes nothing; every
--              movement belongs to an account (foreign key); amounts are positive and directions CREDIT or
--              DEBIT (CHECK). Movements are never changed or deleted: account_app may only SELECT and
--              INSERT. movement has no foreign key to movement_description, so a transaction type the
--              ledger adds later is projected with its code as description until a migration describes it.
-- Locks:       ALTER TABLE market takes an ACCESS EXCLUSIVE lock on a two-row table for an instant.
-- Phase:       expand.
-- Compatible with the previous application version: yes (new column with a default, new tables).
-- Rollback:    forward only; drop the tables and the column in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

ALTER TABLE market ADD COLUMN time_zone text NOT NULL DEFAULT 'Europe/Madrid';
UPDATE market SET time_zone = 'America/Mexico_City'
WHERE code = 'MX';
-- No client inserts markets (account_app has SELECT only); a new market must name its time zone.
-- squawk-ignore ban-drop-default
ALTER TABLE market ALTER COLUMN time_zone DROP DEFAULT;

CREATE TABLE movement_description (
    transaction_type text NOT NULL,
    description      text NOT NULL,
    CONSTRAINT movement_description_pkey PRIMARY KEY (transaction_type),
    CONSTRAINT movement_description_type_format CHECK (transaction_type ~ '^[A-Z][A-Z_]*$')
);

INSERT INTO movement_description (transaction_type, description) VALUES
('DEPOSIT', 'Incoming transfer'),
('INTERNAL_TRANSFER', 'Transfer'),
('HOLD_CAPTURE', 'Card payment'),
('REVERSAL', 'Reversal'),
('ADJUSTMENT', 'Adjustment');

CREATE TABLE movement (
    account_id              uuid        NOT NULL,
    transaction_id          uuid        NOT NULL,
    -- A position within one ledger transaction, which has a handful of entries.
    -- squawk-ignore prefer-bigint-over-int
    line_number             integer     NOT NULL,
    transaction_type        text        NOT NULL,
    direction               text        NOT NULL,
    amount_minor            bigint      NOT NULL,
    balance_after_minor     bigint      NOT NULL,
    reference               text,
    reverses_transaction_id uuid,
    booked_at               timestamptz NOT NULL,
    effective_at            timestamptz NOT NULL,
    CONSTRAINT movement_pkey PRIMARY KEY (account_id, transaction_id, line_number),
    CONSTRAINT movement_account_fkey FOREIGN KEY (account_id) REFERENCES account (id),
    CONSTRAINT movement_direction_known CHECK (direction IN ('CREDIT', 'DEBIT')),
    CONSTRAINT movement_amount_positive CHECK (amount_minor > 0)
);

-- An account's movements, newest first, a page at a time.
CREATE INDEX movement_account_booked
ON movement (account_id, booked_at DESC, transaction_id DESC, line_number DESC);
-- Whether a movement was reversed.
CREATE INDEX movement_reversed ON movement (account_id, reverses_transaction_id)
WHERE reverses_transaction_id IS NOT NULL;

COMMENT ON COLUMN market.time_zone IS 'IANA time zone the market''s customers read dates in, for example Europe/Madrid.';

COMMENT ON TABLE movement_description IS 'What customers read for each ledger transaction type.';
COMMENT ON COLUMN movement_description.transaction_type IS 'The ledger''s transaction type, for example DEPOSIT.';
COMMENT ON COLUMN movement_description.description IS 'The movement''s description, for example Incoming transfer.';

COMMENT ON TABLE movement IS 'The customer''s movements: the ledger''s entries on their accounts, from ledger.entry-posted.v1. Append-only.';
COMMENT ON COLUMN movement.account_id IS 'The account (the ledger account''s owner).';
COMMENT ON COLUMN movement.transaction_id IS 'The ledger transaction.';
COMMENT ON COLUMN movement.line_number IS 'The entry''s position in its transaction.';
COMMENT ON COLUMN movement.transaction_type IS 'The ledger''s transaction type; movement_description gives what customers read.';
COMMENT ON COLUMN movement.direction IS 'CREDIT (money in) or DEBIT (money out).';
COMMENT ON COLUMN movement.amount_minor IS 'Amount in minor units of the account''s currency; always positive.';
COMMENT ON COLUMN movement.balance_after_minor IS 'The account''s ledger balance after the transaction, as the ledger published it.';
COMMENT ON COLUMN movement.reference IS 'The transaction''s reference outside the ledger, such as a rail message or a card authorisation.';
COMMENT ON COLUMN movement.reverses_transaction_id IS 'For a reversal, the transaction it cancels, whose movement then shows as REVERSED.';
COMMENT ON COLUMN movement.booked_at IS 'When the ledger recorded the transaction.';
COMMENT ON COLUMN movement.effective_at IS 'When the movement takes effect; its date is the value date.';

-- Movements are projected and read; nothing changes them.
GRANT SELECT ON movement_description TO account_app;
GRANT SELECT, INSERT ON movement TO account_app;
