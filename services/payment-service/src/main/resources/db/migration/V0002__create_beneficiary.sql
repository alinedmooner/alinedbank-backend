-- Migration:   V0002__create_beneficiary.sql
-- Service:     payment-service (database payment, schema payment)
-- Purpose:     Keep the beneficiaries customers save to pay them again: a name and an account number.
-- Objects:     + table beneficiary, index beneficiary_customer_name, grants to payment_app
-- Normal form: BCNF. Key id -> every other column; (customer_id, identifier_kind, identifier_value) is a
--              second candidate key. The account number is kept in wire format (no spaces, upper case), so
--              equal numbers are equal strings. customer_id refers to customer-service's customer, without a
--              foreign key (each service has its own database).
-- Invariants:  a customer saves an account once (unique key); the kind is IBAN or CLABE and the value has
--              that kind's shape (CHECK); names are 1 to 70 characters, as in the front-end's contract.
--              A beneficiary is a customer's preference, not a financial record: payment_app may delete it,
--              but not change it.
-- Locks:       none (new table).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new table).
-- Rollback:    forward only; drop the table in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE beneficiary (
    id               uuid        NOT NULL,
    customer_id      uuid        NOT NULL,
    beneficiary_name text        NOT NULL,
    identifier_kind  text        NOT NULL,
    identifier_value text        NOT NULL,
    created_at       timestamptz NOT NULL,
    CONSTRAINT beneficiary_pkey PRIMARY KEY (id),
    CONSTRAINT beneficiary_account_key UNIQUE (customer_id, identifier_kind, identifier_value),
    CONSTRAINT beneficiary_name_length CHECK (length(beneficiary_name) BETWEEN 1 AND 70),
    CONSTRAINT beneficiary_kind_known CHECK (identifier_kind IN ('IBAN', 'CLABE')),
    CONSTRAINT beneficiary_value_shape CHECK (
        (identifier_kind = 'IBAN' AND identifier_value ~ '^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$')
        OR (identifier_kind = 'CLABE' AND identifier_value ~ '^[0-9]{18}$')
    )
);

CREATE INDEX beneficiary_customer_name ON beneficiary (customer_id, beneficiary_name);

COMMENT ON TABLE beneficiary IS 'Accounts customers saved to pay again, once per customer and account number.';
COMMENT ON COLUMN beneficiary.id IS 'The beneficiary''s identifier, as the front-end sees it.';
COMMENT ON COLUMN beneficiary.customer_id IS 'The customer who saved it (customer-service''s identifier).';
COMMENT ON COLUMN beneficiary.beneficiary_name IS 'The name the customer gave the payee.';
COMMENT ON COLUMN beneficiary.identifier_kind IS 'IBAN (SEPA) or CLABE (SPEI).';
COMMENT ON COLUMN beneficiary.identifier_value IS 'The account number in wire format: no spaces, upper case.';
COMMENT ON COLUMN beneficiary.created_at IS 'When it was saved.';
COMMENT ON INDEX beneficiary_customer_name IS 'Lists a customer''s beneficiaries by name.';

-- Saved, listed and deleted; never changed.
GRANT SELECT, INSERT, DELETE ON beneficiary TO payment_app;
