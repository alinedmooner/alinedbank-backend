-- Migration:   V0002__create_account.sql
-- Service:     account-service (database account, schema account)
-- Purpose:     Create customer accounts and the sequence their numbers come from.
-- Objects:     + sequence account_number, + table account, + indexes account_customer_ref,
--              account_product_code, grants to account_app
-- Normal form: BCNF. Keys: id, identifier, ledger_account_id; every other column depends on the key
--              alone. The currency and kind of number follow from the product's market and are not stored.
-- Invariants:  an account number (IBAN or CLABE) and a ledger account belong to one account (unique keys);
--              every account has a known product (foreign key); status is ACTIVE, BLOCKED or CLOSED
--              (CHECK); numbers are digits and capital letters only. The service may open accounts and
--              change their nickname and status, never their customer, product, number or ledger
--              account, and never delete one (column-level grants). Account numbers are never reused:
--              the sequence does not cycle.
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new objects).
-- Rollback:    forward only; drop the table and the sequence in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

-- Ten digits: the width of a Spanish account number; a CLABE pads it to eleven.
CREATE SEQUENCE account_number AS bigint MINVALUE 1 MAXVALUE 9999999999 NO CYCLE;

CREATE TABLE account (
    id                uuid        NOT NULL,
    customer_ref      uuid        NOT NULL,
    product_code      text        NOT NULL,
    identifier        text        NOT NULL,
    nickname          text,
    status            text        NOT NULL DEFAULT 'ACTIVE',
    ledger_account_id uuid        NOT NULL,
    opened_on         date        NOT NULL,
    opened_at         timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT account_pkey PRIMARY KEY (id),
    CONSTRAINT account_identifier_key UNIQUE (identifier),
    CONSTRAINT account_ledger_account_key UNIQUE (ledger_account_id),
    CONSTRAINT account_product_fkey FOREIGN KEY (product_code) REFERENCES product (code),
    CONSTRAINT account_identifier_format CHECK (identifier ~ '^[A-Z0-9]{18,34}$'),
    CONSTRAINT account_nickname_length CHECK (nickname IS NULL OR length(btrim(nickname)) BETWEEN 1 AND 40),
    CONSTRAINT account_status_known CHECK (status IN ('ACTIVE', 'BLOCKED', 'CLOSED'))
);

-- A customer's accounts are listed on every visit.
CREATE INDEX account_customer_ref ON account (customer_ref);
-- Supports the foreign key to product.
CREATE INDEX account_product_code ON account (product_code);

COMMENT ON SEQUENCE account_number IS 'Source of account numbers; never reused, so an opening that fails leaves a gap.';

COMMENT ON TABLE account IS 'Customer accounts. Their money lives in the ledger account each one owns.';
COMMENT ON COLUMN account.id IS 'Identifier of the account, derived from the Idempotency-Key of its opening; owner of its ledger account.';
COMMENT ON COLUMN account.customer_ref IS 'The customer who holds the account (customer-service''s identifier, the customer_id claim of their tokens).';
COMMENT ON COLUMN account.product_code IS 'The product, which gives the account''s type, currency and kind of number.';
COMMENT ON COLUMN account.identifier IS 'IBAN or CLABE in electronic format, without spaces.';
COMMENT ON COLUMN account.nickname IS 'Name the customer gave the account, if any.';
COMMENT ON COLUMN account.status IS 'ACTIVE, BLOCKED (money cannot leave) or CLOSED.';
COMMENT ON COLUMN account.ledger_account_id IS 'The ledger account that holds the account''s money.';
COMMENT ON COLUMN account.opened_on IS 'Day the account was opened, in UTC.';
COMMENT ON COLUMN account.opened_at IS 'When the account was stored, by the database clock; orders a customer''s accounts.';

-- Accounts are opened and may be renamed, blocked or closed; nothing else changes.
-- SQLFluff reads "account" as a keyword after ON; here it is the table.
GRANT SELECT, INSERT ON account TO account_app; -- noqa: CP01
GRANT UPDATE (nickname, status) ON account TO account_app; -- noqa: CP01
GRANT USAGE ON SEQUENCE account_number TO account_app;
