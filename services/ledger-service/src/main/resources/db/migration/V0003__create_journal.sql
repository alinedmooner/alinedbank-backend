-- Migration:   V0003__create_journal.sql
-- Service:     ledger-service (database ledger, schema ledger)
-- Purpose:     Create the journal, the append-only record of every balanced transaction and its entries,
--              with database rules that keep it balanced and unchanged whatever writes to it.
-- Objects:     + table journal_transaction, + table journal_entry, + indexes journal_transaction_type_code,
--              journal_entry_account_id, + function journal_check_transaction(uuid), + trigger functions
--              journal_transaction_balanced(), journal_entry_balanced(), journal_refuse_change(),
--              + constraint triggers journal_transaction_balanced, journal_entry_balanced (deferred),
--              + triggers journal_transaction_append_only, journal_entry_append_only, grants to ledger_app
-- Normal form: BCNF. journal_transaction: keys id, idempotency_key, and reverses_transaction_id where
--              present; every other column depends on the key alone. journal_entry: key (transaction_id,
--              line_number) -> account_id, side, amount_minor. An entry's currency is not stored: it is its
--              account's (account_id -> currency_code in ledger_account), so storing it would be a
--              transitive dependency and could disagree with the account.
-- Invariants:  checked at commit by deferred constraint triggers, so they hold even for SQL that bypasses
--              the service: a transaction has two or more entries numbered from 1 without gaps; its
--              debits equal its credits in every currency; its entries are written in the same database
--              transaction as itself, so nothing is added to a recorded transaction; a reversal is the
--              exact mirror of its original, which is not itself a reversal. Checked at once: amounts are
--              positive, sides are D or C (CHECK); a transaction is a REVERSAL if and only if it reverses
--              another, and a transaction is reversed at most once (CHECK, unique key); an idempotency key
--              records one transaction (unique key). The journal is never changed: ledger_app may only
--              SELECT and INSERT, may not choose recorded_at, and statement triggers refuse UPDATE, DELETE
--              and TRUNCATE to every role, the owner included.
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new tables).
-- Rollback:    forward only; the journal is the book of record and is never dropped once it holds data.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE journal_transaction (
    id                      uuid        NOT NULL,
    idempotency_key         text        NOT NULL,
    type_code               text        NOT NULL,
    effective_at            timestamptz NOT NULL,
    recorded_at             timestamptz NOT NULL DEFAULT now(),
    external_ref            text,
    reverses_transaction_id uuid,
    CONSTRAINT journal_transaction_pkey PRIMARY KEY (id),
    CONSTRAINT journal_transaction_idempotency_key_key UNIQUE (idempotency_key),
    CONSTRAINT journal_transaction_reverses_key UNIQUE (reverses_transaction_id),
    CONSTRAINT journal_transaction_type_fkey FOREIGN KEY (type_code) REFERENCES transaction_type (code),
    CONSTRAINT journal_transaction_reverses_fkey FOREIGN KEY (reverses_transaction_id)
    REFERENCES journal_transaction (id),
    CONSTRAINT journal_transaction_idempotency_key_not_blank CHECK (btrim(idempotency_key) <> ''),
    CONSTRAINT journal_transaction_reversal_iff_reverses
    CHECK ((type_code = 'REVERSAL') = (reverses_transaction_id IS NOT NULL)),
    CONSTRAINT journal_transaction_not_its_own_reversal CHECK (reverses_transaction_id <> id)
);

-- Supports the foreign key to transaction_type.
CREATE INDEX journal_transaction_type_code ON journal_transaction (type_code);

CREATE TABLE journal_entry (
    transaction_id uuid    NOT NULL,
    -- A position within one transaction, which has a handful of entries: it cannot outgrow integer.
    -- squawk-ignore prefer-bigint-over-int
    line_number    integer NOT NULL,
    account_id     uuid    NOT NULL,
    side           text    NOT NULL,
    amount_minor   bigint  NOT NULL,
    CONSTRAINT journal_entry_pkey PRIMARY KEY (transaction_id, line_number),
    CONSTRAINT journal_entry_transaction_fkey FOREIGN KEY (transaction_id) REFERENCES journal_transaction (id),
    CONSTRAINT journal_entry_account_fkey FOREIGN KEY (account_id) REFERENCES ledger_account (id),
    CONSTRAINT journal_entry_line_number_positive CHECK (line_number >= 1),
    CONSTRAINT journal_entry_side_known CHECK (side IN ('D', 'C')),
    CONSTRAINT journal_entry_amount_positive CHECK (amount_minor > 0)
);

-- Supports the foreign key to ledger_account and an account's history, newest transactions by key.
CREATE INDEX journal_entry_account_id ON journal_entry (account_id, transaction_id);

CREATE FUNCTION journal_check_transaction(checked_id uuid) RETURNS void
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
DECLARE
    reversed_id      uuid;
    entry_count      bigint;
    last_line        integer;
    unbalanced_in    text;
BEGIN
    SELECT t.reverses_transaction_id INTO reversed_id
    FROM journal_transaction AS t
    WHERE t.id = checked_id;

    SELECT count(*), max(e.line_number) INTO entry_count, last_line
    FROM journal_entry AS e
    WHERE e.transaction_id = checked_id;
    IF entry_count < 2 OR last_line <> entry_count THEN
        RAISE EXCEPTION 'Journal transaction % needs two or more entries numbered from 1', checked_id
            USING ERRCODE = 'check_violation';
    END IF;

    SELECT a.currency_code INTO unbalanced_in
    FROM journal_entry AS e
    INNER JOIN ledger_account AS a ON a.id = e.account_id
    WHERE e.transaction_id = checked_id
    GROUP BY a.currency_code
    HAVING sum(CASE e.side WHEN 'D' THEN e.amount_minor ELSE -e.amount_minor END) <> 0
    LIMIT 1;
    IF FOUND THEN
        RAISE EXCEPTION 'Debits and credits of journal transaction % differ in %', checked_id, unbalanced_in
            USING ERRCODE = 'check_violation';
    END IF;

    -- Rows written by one database transaction share its id (xmin): an entry with another one was added
    -- to a transaction that had already been recorded.
    IF EXISTS (
        SELECT 1
        FROM journal_entry AS e
        INNER JOIN journal_transaction AS t ON t.id = e.transaction_id
        WHERE e.transaction_id = checked_id AND NOT (e.xmin = t.xmin)
    ) THEN
        RAISE EXCEPTION 'Entries cannot be added to the recorded journal transaction %', checked_id
            USING ERRCODE = 'check_violation';
    END IF;

    IF reversed_id IS NOT NULL THEN
        IF EXISTS (
            SELECT 1 FROM journal_transaction AS t
            WHERE t.id = reversed_id AND t.reverses_transaction_id IS NOT NULL
        ) THEN
            RAISE EXCEPTION 'Journal transaction % reverses a reversal', checked_id
                USING ERRCODE = 'check_violation';
        END IF;
        IF EXISTS (
            (
                SELECT o.account_id, CASE o.side WHEN 'D' THEN 'C' ELSE 'D' END, o.amount_minor
                FROM journal_entry AS o WHERE o.transaction_id = reversed_id
                EXCEPT ALL
                SELECT r.account_id, r.side, r.amount_minor
                FROM journal_entry AS r WHERE r.transaction_id = checked_id
            )
            UNION ALL
            (
                SELECT r.account_id, r.side, r.amount_minor
                FROM journal_entry AS r WHERE r.transaction_id = checked_id
                EXCEPT ALL
                SELECT o.account_id, CASE o.side WHEN 'D' THEN 'C' ELSE 'D' END, o.amount_minor
                FROM journal_entry AS o WHERE o.transaction_id = reversed_id
            )
        ) THEN
            RAISE EXCEPTION 'Journal transaction % does not mirror the transaction it reverses', checked_id
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;
END
$$;

CREATE FUNCTION journal_transaction_balanced() RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    PERFORM journal_check_transaction(NEW.id);
    RETURN NULL;
END
$$;

CREATE FUNCTION journal_entry_balanced() RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    PERFORM journal_check_transaction(NEW.transaction_id);
    RETURN NULL;
END
$$;

CREATE FUNCTION journal_refuse_change() RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'The journal is append-only: % on % is refused', tg_op, tg_table_name
        USING ERRCODE = 'restrict_violation', HINT = 'Record a reversal instead.';
END
$$;

-- Deferred to the commit, when every entry of the transaction has been written.
CREATE CONSTRAINT TRIGGER journal_transaction_balanced
AFTER INSERT ON journal_transaction
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION journal_transaction_balanced();

CREATE CONSTRAINT TRIGGER journal_entry_balanced
AFTER INSERT ON journal_entry
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION journal_entry_balanced();

-- Statement triggers fire even when no row matches, and also for the owner.
CREATE TRIGGER journal_transaction_append_only
BEFORE UPDATE OR DELETE OR TRUNCATE ON journal_transaction
FOR EACH STATEMENT EXECUTE FUNCTION journal_refuse_change();

CREATE TRIGGER journal_entry_append_only
BEFORE UPDATE OR DELETE OR TRUNCATE ON journal_entry
FOR EACH STATEMENT EXECUTE FUNCTION journal_refuse_change();

COMMENT ON TABLE journal_transaction IS 'Balanced transactions: the only way money moves in the ledger. Append-only.';
COMMENT ON COLUMN journal_transaction.id IS 'Identifier of the transaction.';
COMMENT ON COLUMN journal_transaction.idempotency_key IS 'Key derived from the cause of the transaction, such as payment:{id}:capture; a retry with the same key records nothing new.';
COMMENT ON COLUMN journal_transaction.type_code IS 'Kind of transaction (transaction_type).';
COMMENT ON COLUMN journal_transaction.effective_at IS 'When the movement takes effect for the customer.';
COMMENT ON COLUMN journal_transaction.recorded_at IS 'When the transaction was recorded, by the database clock; the service cannot set it.';
COMMENT ON COLUMN journal_transaction.external_ref IS 'Reference outside the ledger, such as a payment id or a rail message id, if any.';
COMMENT ON COLUMN journal_transaction.reverses_transaction_id IS 'For a REVERSAL, the transaction it cancels; a transaction is reversed at most once.';

COMMENT ON TABLE journal_entry IS 'Entries of journal transactions: one positive amount on one side of one account. Append-only.';
COMMENT ON COLUMN journal_entry.transaction_id IS 'The transaction the entry belongs to.';
COMMENT ON COLUMN journal_entry.line_number IS 'Position of the entry in its transaction, from 1 without gaps.';
COMMENT ON COLUMN journal_entry.account_id IS 'The ledger account; its currency is the currency of the amount.';
COMMENT ON COLUMN journal_entry.side IS 'D (debit) or C (credit).';
COMMENT ON COLUMN journal_entry.amount_minor IS 'Amount in minor units of the account''s currency; always positive.';

COMMENT ON FUNCTION journal_check_transaction(uuid) IS 'Raises check_violation unless the transaction has two or more entries numbered from 1, balances in every currency, had its entries written with it and, if a reversal, mirrors an original that is not a reversal.';
COMMENT ON FUNCTION journal_transaction_balanced() IS 'Trigger function: checks a newly recorded transaction at commit.';
COMMENT ON FUNCTION journal_entry_balanced() IS 'Trigger function: checks the transaction of a newly written entry at commit.';
COMMENT ON FUNCTION journal_refuse_change() IS 'Trigger function: refuses UPDATE, DELETE and TRUNCATE on the journal with restrict_violation.';
COMMENT ON TRIGGER journal_transaction_balanced ON journal_transaction IS 'At commit, refuses a transaction that does not balance, lacks entries or is not a proper reversal.';
COMMENT ON TRIGGER journal_entry_balanced ON journal_entry IS 'At commit, refuses entries that unbalance their transaction or are added to a recorded one.';
COMMENT ON TRIGGER journal_transaction_append_only ON journal_transaction IS 'Refuses UPDATE, DELETE and TRUNCATE to every role, the owner included.';
COMMENT ON TRIGGER journal_entry_append_only ON journal_entry IS 'Refuses UPDATE, DELETE and TRUNCATE to every role, the owner included.';

-- The service records and reads; the database sets recorded_at.
GRANT SELECT ON journal_transaction, journal_entry TO ledger_app;
GRANT INSERT (id, idempotency_key, type_code, effective_at, external_ref, reverses_transaction_id)
ON journal_transaction TO ledger_app;
GRANT INSERT ON journal_entry TO ledger_app;
REVOKE EXECUTE ON FUNCTION journal_check_transaction(uuid) FROM public;
GRANT EXECUTE ON FUNCTION journal_check_transaction(uuid) TO ledger_app;
