-- Migration:   V0001__create_reference_data.sql
-- Service:     ledger-service (database ledger, schema ledger)
-- Purpose:     Create the reference data every ledger account and transaction points to: ISO 4217
--              currencies, the five account classes with their normal sides, account purposes and
--              transaction types.
-- Objects:     + table currency, + table account_class, + table account_purpose (+ index on class_code),
--              + table transaction_type, their rows, SELECT for ledger_app
-- Normal form: BCNF. currency: code -> numeric_code, minor_unit, english_name; numeric_code is also a key.
--              account_class: code -> normal_side, description. account_purpose: code -> class_code,
--              description; the class of an account follows from its purpose, so ledger accounts store the
--              purpose only (storing both would be a transitive dependency). transaction_type: code ->
--              description.
-- Invariants:  codes have a fixed shape and normal sides are D or C (CHECK constraints); every purpose
--              names an existing class (foreign key). The service only reads these tables: they change by
--              migration, never at run time (ledger_app has SELECT only).
-- Locks:       none (new objects only).
-- Phase:       expand.
-- Compatible with the previous application version: yes (first version).
-- Rollback:    forward only; drop the four tables in a new migration before anything references them.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE currency (
    code         text     NOT NULL,
    numeric_code text     NOT NULL,
    -- Minor digits of an ISO 4217 currency, bounded by a CHECK (0 to 4): it cannot outgrow smallint.
    -- squawk-ignore prefer-bigint-over-smallint
    minor_unit   smallint NOT NULL,
    english_name text     NOT NULL,
    CONSTRAINT currency_pkey PRIMARY KEY (code),
    CONSTRAINT currency_numeric_code_key UNIQUE (numeric_code),
    CONSTRAINT currency_code_format CHECK (code ~ '^[A-Z]{3}$'),
    CONSTRAINT currency_numeric_code_format CHECK (numeric_code ~ '^[0-9]{3}$'),
    CONSTRAINT currency_minor_unit_range CHECK (minor_unit BETWEEN 0 AND 4)
);

CREATE TABLE account_class (
    code        text NOT NULL,
    normal_side text NOT NULL,
    description text NOT NULL,
    CONSTRAINT account_class_pkey PRIMARY KEY (code),
    CONSTRAINT account_class_code_known CHECK (code IN ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE')),
    CONSTRAINT account_class_normal_side_known CHECK (normal_side IN ('D', 'C'))
);

CREATE TABLE account_purpose (
    code        text NOT NULL,
    class_code  text NOT NULL,
    description text NOT NULL,
    CONSTRAINT account_purpose_pkey PRIMARY KEY (code),
    CONSTRAINT account_purpose_class_fkey FOREIGN KEY (class_code) REFERENCES account_class (code),
    CONSTRAINT account_purpose_code_format CHECK (code ~ '^[A-Z][A-Z_]*$')
);

CREATE INDEX account_purpose_class_code ON account_purpose (class_code);

CREATE TABLE transaction_type (
    code        text NOT NULL,
    description text NOT NULL,
    CONSTRAINT transaction_type_pkey PRIMARY KEY (code),
    CONSTRAINT transaction_type_code_format CHECK (code ~ '^[A-Z][A-Z_]*$')
);

INSERT INTO currency (code, numeric_code, minor_unit, english_name) VALUES
('EUR', '978', 2, 'Euro'),
('MXN', '484', 2, 'Mexican peso'),
('USD', '840', 2, 'US dollar');

INSERT INTO account_class (code, normal_side, description) VALUES
('ASSET', 'D', 'What the bank owns or is owed'),
('LIABILITY', 'C', 'What the bank owes, such as its customers'' money'),
('EQUITY', 'C', 'The owners'' stake in the bank'),
('INCOME', 'C', 'What the bank earns'),
('EXPENSE', 'D', 'What the bank spends');

INSERT INTO account_purpose (code, class_code, description) VALUES
('CUSTOMER', 'LIABILITY', 'Money held for a customer; backs one account of account-service'),
('NOSTRO', 'ASSET', 'The bank''s money at the central bank or a correspondent bank'),
('CLEARING', 'ASSET', 'Money in transit between the bank and a payment rail'),
('SUSPENSE', 'LIABILITY', 'Money received that cannot be attributed yet'),
('FEE_INCOME', 'INCOME', 'Fees charged to customers'),
('INTEREST_INCOME', 'INCOME', 'Interest charged on loans and overdrafts'),
('INTEREST_EXPENSE', 'EXPENSE', 'Interest paid on deposits'),
('RECONCILIATION', 'ASSET', 'Differences found by reconciliation, kept visible until explained'),
('CAPITAL', 'EQUITY', 'Capital contributed by the bank''s owners');

INSERT INTO transaction_type (code, description) VALUES
('DEPOSIT', 'Money received from outside the bank for a customer'),
('INTERNAL_TRANSFER', 'Money moved between two accounts of the bank'),
('REVERSAL', 'The exact mirror of an earlier transaction, which it cancels'),
('ADJUSTMENT', 'A correction approved by two employees');

COMMENT ON TABLE currency IS 'ISO 4217 currencies the ledger knows.';
COMMENT ON COLUMN currency.code IS 'Alphabetic code, for example EUR.';
COMMENT ON COLUMN currency.numeric_code IS 'Numeric code, for example 978.';
COMMENT ON COLUMN currency.minor_unit IS 'Number of minor digits: amounts are stored as whole minor units.';
COMMENT ON COLUMN currency.english_name IS 'English name of the currency.';

COMMENT ON TABLE account_class IS 'The five classes of double-entry bookkeeping.';
COMMENT ON COLUMN account_class.code IS 'ASSET, LIABILITY, EQUITY, INCOME or EXPENSE.';
COMMENT ON COLUMN account_class.normal_side IS 'Side that increases accounts of the class: D (debit) or C (credit).';
COMMENT ON COLUMN account_class.description IS 'What accounts of the class represent.';

COMMENT ON TABLE account_purpose IS 'What a ledger account is for; decides its class.';
COMMENT ON COLUMN account_purpose.code IS 'Purpose code, upper snake case, for example CUSTOMER or NOSTRO.';
COMMENT ON COLUMN account_purpose.class_code IS 'Class of every account with this purpose.';
COMMENT ON COLUMN account_purpose.description IS 'What accounts with this purpose hold.';

COMMENT ON TABLE transaction_type IS 'Kinds of journal transaction.';
COMMENT ON COLUMN transaction_type.code IS 'Type code, upper snake case.';
COMMENT ON COLUMN transaction_type.description IS 'What a transaction of this type records.';

-- Reference data changes by migration only.
GRANT SELECT ON currency, account_class, account_purpose, transaction_type TO ledger_app;
