-- Migration:   V0004__create_account_balance.sql
-- Service:     ledger-service (database ledger, schema ledger)
-- Purpose:     Keep each account's posted totals and held amount, maintained by the database from the
--              journal, so a posting locks and reads one row per account instead of its whole history; and
--              refuse at commit any change that leaves a customer's available balance negative.
-- Objects:     + table account_balance (one row per ledger account, filled for existing accounts), + view
--              account_balance_drift, + function account_balance_check_funds(uuid), + trigger functions
--              ledger_account_open_balance(), journal_entry_apply_to_balance() (both SECURITY DEFINER),
--              account_balance_funds(), ledger_account_overdraft_covered(), + triggers
--              ledger_account_open_balance, journal_entry_apply_to_balance, + constraint triggers
--              account_balance_funds, ledger_account_overdraft_covered (deferred), grants to ledger_app
-- Normal form: account_balance is the ledger's one documented denormalization. posted_debits_minor and
--              posted_credits_minor are derived from journal_entry (the sum per account and side), and
--              held_minor will be derived from holds. They are kept because a posting must lock and read a
--              balance in constant time. Only the database writes them, from triggers, and
--              account_balance_drift lists every account where they disagree with the journal. Apart from
--              that, BCNF: key account_id.
-- Invariants:  every ledger account has exactly one balance row (trigger on insert, primary key and foreign
--              key); totals are never negative (CHECK); the stored totals equal the journal's
--              (account_balance_drift is empty), because only SECURITY DEFINER triggers owned by
--              ledger_owner write them and ledger_app may only read them. At commit, no customer account has
--              credits - debits - held + overdraft limit below zero, whether an entry, a hold or a lower
--              overdraft limit would make it so (deferred constraint triggers). The bank's own accounts have
--              no floor.
-- Locks:       CREATE TRIGGER on ledger_account and journal_entry takes a SHARE ROW EXCLUSIVE lock, which
--              blocks writes to them until this migration commits; the backfill runs after the triggers exist,
--              so no entry can be written between the backfill and the trigger that maintains the totals.
-- Phase:       expand.
-- Compatible with the previous application version: yes; it neither reads nor writes the new table, and its
--              postings keep the totals right through the triggers.
-- Rollback:    forward only; drop the triggers, functions, view and table in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE account_balance (
    account_id           uuid   NOT NULL,
    posted_debits_minor  bigint NOT NULL DEFAULT 0,
    posted_credits_minor bigint NOT NULL DEFAULT 0,
    held_minor           bigint NOT NULL DEFAULT 0,
    CONSTRAINT account_balance_pkey PRIMARY KEY (account_id),
    CONSTRAINT account_balance_account_fkey FOREIGN KEY (account_id) REFERENCES ledger_account (id),
    CONSTRAINT account_balance_totals_not_negative
    CHECK (posted_debits_minor >= 0 AND posted_credits_minor >= 0 AND held_minor >= 0)
);

CREATE FUNCTION account_balance_check_funds(checked_account uuid) RETURNS void
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
DECLARE
    available bigint;
BEGIN
    -- Customer accounts are liabilities: their balance is credits minus debits.
    SELECT b.posted_credits_minor - b.posted_debits_minor - b.held_minor + a.overdraft_limit_minor
    INTO available
    FROM account_balance AS b
    INNER JOIN ledger_account AS a ON a.id = b.account_id
    WHERE b.account_id = checked_account AND a.owner_ref IS NOT NULL;
    IF available < 0 THEN
        RAISE EXCEPTION 'Insufficient funds: the available balance of account % would be %', checked_account,
            available
            USING ERRCODE = 'check_violation';
    END IF;
END
$$;

CREATE FUNCTION ledger_account_open_balance() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    INSERT INTO account_balance (account_id) VALUES (NEW.id);
    RETURN NULL;
END
$$;

CREATE FUNCTION journal_entry_apply_to_balance() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    UPDATE account_balance
    SET
        posted_debits_minor = posted_debits_minor + CASE WHEN NEW.side = 'D' THEN NEW.amount_minor ELSE 0 END,
        posted_credits_minor = posted_credits_minor + CASE WHEN NEW.side = 'C' THEN NEW.amount_minor ELSE 0 END
    WHERE account_id = NEW.account_id;
    RETURN NULL;
END
$$;

CREATE FUNCTION account_balance_funds() RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    PERFORM account_balance_check_funds(NEW.account_id);
    RETURN NULL;
END
$$;

CREATE FUNCTION ledger_account_overdraft_covered() RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, ledger
AS $$
BEGIN
    PERFORM account_balance_check_funds(NEW.id);
    RETURN NULL;
END
$$;

CREATE TRIGGER ledger_account_open_balance
AFTER INSERT ON ledger_account
FOR EACH ROW EXECUTE FUNCTION ledger_account_open_balance();

CREATE TRIGGER journal_entry_apply_to_balance
AFTER INSERT ON journal_entry
FOR EACH ROW EXECUTE FUNCTION journal_entry_apply_to_balance();

-- Deferred to the commit, so a transaction is judged on its net effect on each account.
CREATE CONSTRAINT TRIGGER account_balance_funds
AFTER UPDATE ON account_balance
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION account_balance_funds();

CREATE CONSTRAINT TRIGGER ledger_account_overdraft_covered
AFTER UPDATE OF overdraft_limit_minor ON ledger_account
DEFERRABLE INITIALLY DEFERRED
FOR EACH ROW EXECUTE FUNCTION ledger_account_overdraft_covered();

-- After the triggers: their locks keep new entries out until this migration commits.
INSERT INTO account_balance (account_id, posted_debits_minor, posted_credits_minor)
SELECT
    a.id,
    coalesce(sum(e.amount_minor) FILTER (WHERE e.side = 'D'), 0) AS posted_debits_minor,
    coalesce(sum(e.amount_minor) FILTER (WHERE e.side = 'C'), 0) AS posted_credits_minor
FROM ledger_account AS a
LEFT JOIN journal_entry AS e ON a.id = e.account_id
GROUP BY a.id;

CREATE VIEW account_balance_drift AS
WITH journal_totals AS (
    SELECT
        e.account_id,
        sum(e.amount_minor) FILTER (WHERE e.side = 'D') AS debits_minor,
        sum(e.amount_minor) FILTER (WHERE e.side = 'C') AS credits_minor
    FROM journal_entry AS e
    GROUP BY e.account_id
)

SELECT
    b.account_id,
    b.posted_debits_minor,
    b.posted_credits_minor,
    coalesce(j.debits_minor, 0) AS journal_debits_minor,
    coalesce(j.credits_minor, 0) AS journal_credits_minor
FROM account_balance AS b
LEFT JOIN journal_totals AS j ON b.account_id = j.account_id
WHERE
    b.posted_debits_minor <> coalesce(j.debits_minor, 0)
    OR b.posted_credits_minor <> coalesce(j.credits_minor, 0);

COMMENT ON TABLE account_balance IS 'Posted totals and held amount per ledger account, written only by database triggers. Documented denormalization of the journal; see account_balance_drift.';
COMMENT ON COLUMN account_balance.account_id IS 'The ledger account.';
COMMENT ON COLUMN account_balance.posted_debits_minor IS 'Sum of the account''s debit entries, in minor units.';
COMMENT ON COLUMN account_balance.posted_credits_minor IS 'Sum of the account''s credit entries, in minor units.';
COMMENT ON COLUMN account_balance.held_minor IS 'Sum of the account''s open holds, in minor units.';

COMMENT ON VIEW account_balance_drift IS 'Accounts whose stored totals disagree with the journal; always empty unless something bypassed the triggers.';
COMMENT ON COLUMN account_balance_drift.account_id IS 'The ledger account.';
COMMENT ON COLUMN account_balance_drift.posted_debits_minor IS 'Stored debit total.';
COMMENT ON COLUMN account_balance_drift.posted_credits_minor IS 'Stored credit total.';
COMMENT ON COLUMN account_balance_drift.journal_debits_minor IS 'Debit total computed from the journal.';
COMMENT ON COLUMN account_balance_drift.journal_credits_minor IS 'Credit total computed from the journal.';

COMMENT ON FUNCTION account_balance_check_funds(uuid) IS 'Raises check_violation if a customer account''s credits - debits - held + overdraft limit is below zero; ignores the bank''s own accounts.';
COMMENT ON FUNCTION ledger_account_open_balance() IS 'Trigger function (SECURITY DEFINER): opens the balance of a new ledger account.';
COMMENT ON FUNCTION journal_entry_apply_to_balance() IS 'Trigger function (SECURITY DEFINER): adds a new entry to its account''s posted totals.';
COMMENT ON FUNCTION account_balance_funds() IS 'Trigger function: checks the funds of an account whose balance changed, at commit.';
COMMENT ON FUNCTION ledger_account_overdraft_covered() IS 'Trigger function: checks the funds of an account whose overdraft limit changed, at commit.';
COMMENT ON TRIGGER ledger_account_open_balance ON ledger_account IS 'Every ledger account gets its balance row when it is opened.';
COMMENT ON TRIGGER ledger_account_overdraft_covered ON ledger_account IS 'At commit, refuses an overdraft limit lower than what the customer already uses.';
COMMENT ON TRIGGER journal_entry_apply_to_balance ON journal_entry IS 'Keeps account_balance equal to the journal.';
COMMENT ON TRIGGER account_balance_funds ON account_balance IS 'At commit, refuses a customer balance below zero plus the overdraft limit.';

-- The service reads balances; only the triggers above write them.
GRANT SELECT ON account_balance, account_balance_drift TO ledger_app;
REVOKE EXECUTE ON FUNCTION account_balance_check_funds(uuid) FROM public;
GRANT EXECUTE ON FUNCTION account_balance_check_funds(uuid) TO ledger_app;
