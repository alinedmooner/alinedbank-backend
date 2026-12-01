-- Migration:   V0002__create_ledger_account.sql
-- Service:     ledger-service (database ledger, schema ledger)
-- Purpose:     Create the ledger accounts and open the bank's system accounts in each operating
--              currency (EUR for Spain, MXN for Mexico).
-- Objects:     + table ledger_account, + indexes ledger_account_owner_ref_key (unique, partial),
--              ledger_account_purpose_code, ledger_account_currency_code, 16 system accounts, grants to
--              ledger_app
-- Normal form: BCNF. Keys: id, code, and owner_ref where present. Every other column depends on the key
--              alone; the account class is not stored because it follows from purpose_code (see
--              V0001__create_reference_data.sql).
-- Invariants:  an account backs a customer account (owner_ref) if and only if its purpose is CUSTOMER,
--              and an owner has one ledger account (CHECK, partial unique index); the overdraft limit is
--              not negative and the status is OPEN, BLOCKED or CLOSED (CHECK). The service may open
--              accounts and change their status and overdraft limit, never their identity, purpose or
--              currency, and never delete one (column-level grants).
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new table).
-- Rollback:    forward only; drop the table in a new migration before anything references it.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE ledger_account (
    id                    uuid        NOT NULL,
    code                  text        NOT NULL,
    purpose_code          text        NOT NULL,
    currency_code         text        NOT NULL,
    owner_ref             uuid,
    overdraft_limit_minor bigint      NOT NULL DEFAULT 0,
    status                text        NOT NULL DEFAULT 'OPEN',
    opened_at             timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ledger_account_pkey PRIMARY KEY (id),
    CONSTRAINT ledger_account_code_key UNIQUE (code),
    CONSTRAINT ledger_account_purpose_fkey FOREIGN KEY (purpose_code) REFERENCES account_purpose (code),
    CONSTRAINT ledger_account_currency_fkey FOREIGN KEY (currency_code) REFERENCES currency (code),
    CONSTRAINT ledger_account_owner_iff_customer CHECK ((purpose_code = 'CUSTOMER') = (owner_ref IS NOT NULL)),
    CONSTRAINT ledger_account_code_format CHECK (code ~ '^[A-Z0-9][A-Za-z0-9_.-]*$'),
    CONSTRAINT ledger_account_overdraft_not_negative CHECK (overdraft_limit_minor >= 0),
    CONSTRAINT ledger_account_status_known CHECK (status IN ('OPEN', 'BLOCKED', 'CLOSED'))
);

-- One ledger account per customer account; system accounts have no owner.
CREATE UNIQUE INDEX ledger_account_owner_ref_key ON ledger_account (owner_ref) WHERE owner_ref IS NOT NULL;
CREATE INDEX ledger_account_purpose_code ON ledger_account (purpose_code);
CREATE INDEX ledger_account_currency_code ON ledger_account (currency_code);

-- System accounts, with fixed identifiers so every environment has the same chart.
INSERT INTO ledger_account (id, code, purpose_code, currency_code) VALUES
('00000000-0000-4000-8000-00000000e001', 'EUR.NOSTRO', 'NOSTRO', 'EUR'),
('00000000-0000-4000-8000-00000000e002', 'EUR.CLEARING', 'CLEARING', 'EUR'),
('00000000-0000-4000-8000-00000000e003', 'EUR.SUSPENSE', 'SUSPENSE', 'EUR'),
('00000000-0000-4000-8000-00000000e004', 'EUR.FEE_INCOME', 'FEE_INCOME', 'EUR'),
('00000000-0000-4000-8000-00000000e005', 'EUR.INTEREST_INCOME', 'INTEREST_INCOME', 'EUR'),
('00000000-0000-4000-8000-00000000e006', 'EUR.INTEREST_EXPENSE', 'INTEREST_EXPENSE', 'EUR'),
('00000000-0000-4000-8000-00000000e007', 'EUR.RECONCILIATION', 'RECONCILIATION', 'EUR'),
('00000000-0000-4000-8000-00000000e008', 'EUR.CAPITAL', 'CAPITAL', 'EUR'),
('00000000-0000-4000-8000-00000000d001', 'MXN.NOSTRO', 'NOSTRO', 'MXN'),
('00000000-0000-4000-8000-00000000d002', 'MXN.CLEARING', 'CLEARING', 'MXN'),
('00000000-0000-4000-8000-00000000d003', 'MXN.SUSPENSE', 'SUSPENSE', 'MXN'),
('00000000-0000-4000-8000-00000000d004', 'MXN.FEE_INCOME', 'FEE_INCOME', 'MXN'),
('00000000-0000-4000-8000-00000000d005', 'MXN.INTEREST_INCOME', 'INTEREST_INCOME', 'MXN'),
('00000000-0000-4000-8000-00000000d006', 'MXN.INTEREST_EXPENSE', 'INTEREST_EXPENSE', 'MXN'),
('00000000-0000-4000-8000-00000000d007', 'MXN.RECONCILIATION', 'RECONCILIATION', 'MXN'),
('00000000-0000-4000-8000-00000000d008', 'MXN.CAPITAL', 'CAPITAL', 'MXN');

COMMENT ON TABLE ledger_account IS 'Accounts of the ledger: one per customer account of account-service, plus the bank''s own accounts per currency.';
COMMENT ON COLUMN ledger_account.id IS 'Identifier, used by other services to refer to the account.';
COMMENT ON COLUMN ledger_account.code IS 'Stable readable code: <currency>.<purpose> for system accounts.';
COMMENT ON COLUMN ledger_account.purpose_code IS 'What the account is for; decides its class through account_purpose.';
COMMENT ON COLUMN ledger_account.currency_code IS 'Currency of every amount posted to the account; never changes.';
COMMENT ON COLUMN ledger_account.owner_ref IS 'The account-service account this ledger account backs; NULL for system accounts.';
COMMENT ON COLUMN ledger_account.overdraft_limit_minor IS 'How far below zero the available balance may go, in minor units.';
COMMENT ON COLUMN ledger_account.status IS 'OPEN accepts postings; BLOCKED refuses them for now; CLOSED for good.';
COMMENT ON COLUMN ledger_account.opened_at IS 'When the account was opened, by the database clock.';

-- Accounts are opened and their status and limit change; nothing else does, and nothing is deleted.
GRANT SELECT, INSERT ON ledger_account TO ledger_app;
GRANT UPDATE (status, overdraft_limit_minor) ON ledger_account TO ledger_app;
