-- Migration:   V0003__create_outgoing_payment.sql
-- Service:     payment-service (database payment, schema payment)
-- Purpose:     Keep the payments customers order, the statuses they go through, and their strong customer
--              authentication: a one-time code bound to the amount and payee, and every attempt at it.
-- Objects:     + tables payment_rail (and its rows), outgoing_payment, payment_status_change,
--              payment_authorisation, payment_authorisation_attempt; + indexes outgoing_payment_customer, outgoing_payment_rail;
--              grants to payment_app
-- Normal form: BCNF. payment_rail: code -> rail_name. outgoing_payment: id -> every other column; end_to_end_id
--              is a second candidate key. The order is stored as given and never changes; its status is not a
--              column but the latest payment_status_change, keyed (payment_id, change_no), so a status change is
--              an insert and two concurrent changes cannot both follow the same one. payment_authorisation:
--              payment_id -> code_digest, expires_at, max_attempts. payment_authorisation_attempt:
--              (payment_id, attempt_no) -> succeeded, attempted_at; the attempts left are derived. Account ids,
--              the hold and the customer belong to other services, without foreign keys.
-- Invariants:  amounts are positive and currencies ISO 4217 codes (CHECK); rails come from payment_rail (FK);
--              statuses come from a closed set (CHECK); change and attempt numbers start at 1 and are unique per
--              payment (primary keys); a payment has at most one authorisation. Nothing is changed or deleted:
--              payment_app may only SELECT and INSERT.
-- Locks:       none (new tables).
-- Phase:       expand.
-- Compatible with the previous application version: yes (new tables).
-- Rollback:    forward only; drop the tables in a new migration.

-- Fail fast rather than queue behind long transactions; both last until the end of this migration.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TABLE payment_rail (
    code      text NOT NULL,
    rail_name text NOT NULL,
    CONSTRAINT payment_rail_pkey PRIMARY KEY (code)
);

INSERT INTO payment_rail (code, rail_name) VALUES
('sepa-instant', 'SEPA Instant Credit Transfer'),
('sepa-credit-transfer', 'SEPA Credit Transfer'),
('spei', 'SPEI');

CREATE TABLE outgoing_payment (
    id                         uuid        NOT NULL,
    customer_id                uuid        NOT NULL,
    request_hash               text        NOT NULL,
    debtor_account_id          uuid        NOT NULL,
    debtor_ledger_account_id   uuid        NOT NULL,
    creditor_name              text        NOT NULL,
    creditor_identifier_kind   text        NOT NULL,
    creditor_identifier_value  text        NOT NULL,
    creditor_account_id        uuid        NOT NULL,
    creditor_ledger_account_id uuid        NOT NULL,
    amount_minor               bigint      NOT NULL,
    currency_code              text        NOT NULL,
    rail_code                  text        NOT NULL,
    remittance_information     text,
    end_to_end_id              text        NOT NULL,
    hold_id                    uuid        NOT NULL,
    created_at                 timestamptz NOT NULL,
    CONSTRAINT outgoing_payment_pkey PRIMARY KEY (id),
    CONSTRAINT outgoing_payment_end_to_end_key UNIQUE (end_to_end_id),
    CONSTRAINT outgoing_payment_rail_fkey FOREIGN KEY (rail_code) REFERENCES payment_rail (code),
    CONSTRAINT outgoing_payment_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT outgoing_payment_currency_format CHECK (currency_code ~ '^[A-Z]{3}$'),
    CONSTRAINT outgoing_payment_kind_known CHECK (creditor_identifier_kind IN ('IBAN', 'CLABE')),
    CONSTRAINT outgoing_payment_creditor_name_length CHECK (length(creditor_name) BETWEEN 1 AND 70),
    CONSTRAINT outgoing_payment_remittance_length CHECK (length(remittance_information) <= 140),
    CONSTRAINT outgoing_payment_end_to_end_length CHECK (length(end_to_end_id) BETWEEN 1 AND 35)
);

CREATE INDEX outgoing_payment_customer ON outgoing_payment (customer_id, created_at);

CREATE INDEX outgoing_payment_rail ON outgoing_payment (rail_code);

CREATE TABLE payment_status_change (
    payment_id uuid        NOT NULL,
    -- A payment changes status a handful of times.
    -- squawk-ignore prefer-bigint-over-int
    change_no  integer     NOT NULL,
    status     text        NOT NULL,
    reason     text,
    changed_at timestamptz NOT NULL,
    CONSTRAINT payment_status_change_pkey PRIMARY KEY (payment_id, change_no),
    CONSTRAINT payment_status_change_payment_fkey FOREIGN KEY (payment_id) REFERENCES outgoing_payment (id),
    CONSTRAINT payment_status_change_no_positive CHECK (change_no > 0),
    CONSTRAINT payment_status_change_status_known CHECK (
        status IN (
            'CREATED', 'PENDING_AUTHORISATION', 'VALIDATED', 'SCREENED', 'RESERVED', 'SUBMITTED',
            'SETTLED', 'REJECTED', 'RETURNED', 'CANCELLED'
        )
    )
);

CREATE TABLE payment_authorisation (
    payment_id   uuid        NOT NULL,
    code_digest  text        NOT NULL,
    expires_at   timestamptz NOT NULL,
    -- A few attempts at most.
    -- squawk-ignore prefer-bigint-over-int
    max_attempts integer     NOT NULL,
    CONSTRAINT payment_authorisation_pkey PRIMARY KEY (payment_id),
    CONSTRAINT payment_authorisation_payment_fkey FOREIGN KEY (payment_id) REFERENCES outgoing_payment (id),
    CONSTRAINT payment_authorisation_attempts_positive CHECK (max_attempts > 0)
);

CREATE TABLE payment_authorisation_attempt (
    payment_id   uuid        NOT NULL,
    -- Attempts stop at max_attempts wrong codes.
    -- squawk-ignore prefer-bigint-over-int
    attempt_no   integer     NOT NULL,
    succeeded    boolean     NOT NULL,
    attempted_at timestamptz NOT NULL,
    CONSTRAINT payment_authorisation_attempt_pkey PRIMARY KEY (payment_id, attempt_no),
    CONSTRAINT payment_authorisation_attempt_authorisation_fkey
    FOREIGN KEY (payment_id) REFERENCES payment_authorisation (payment_id),
    CONSTRAINT payment_authorisation_attempt_no_positive CHECK (attempt_no > 0)
);

COMMENT ON TABLE payment_rail IS 'The rails a customer may choose; transfers between AlinedBank customers settle internally on any.';
COMMENT ON COLUMN payment_rail.code IS 'The rail''s code in the front-end''s contract, for example sepa-instant.';
COMMENT ON COLUMN payment_rail.rail_name IS 'The rail''s name.';

COMMENT ON TABLE outgoing_payment IS 'Payments customers ordered, as ordered; never changed. Their status is in payment_status_change.';
COMMENT ON COLUMN outgoing_payment.id IS 'The payment, derived from the customer and their Idempotency-Key.';
COMMENT ON COLUMN outgoing_payment.customer_id IS 'The customer who ordered it (customer-service''s identifier).';
COMMENT ON COLUMN outgoing_payment.request_hash IS 'SHA-256 of the order, to refuse the same Idempotency-Key for another order.';
COMMENT ON COLUMN outgoing_payment.debtor_account_id IS 'The account paid from (account-service''s identifier).';
COMMENT ON COLUMN outgoing_payment.debtor_ledger_account_id IS 'Its ledger account, where the funds are held.';
COMMENT ON COLUMN outgoing_payment.creditor_name IS 'The payee''s name as the customer gave it.';
COMMENT ON COLUMN outgoing_payment.creditor_identifier_kind IS 'IBAN or CLABE.';
COMMENT ON COLUMN outgoing_payment.creditor_identifier_value IS 'The payee''s account number in wire format.';
COMMENT ON COLUMN outgoing_payment.creditor_account_id IS 'The payee''s AlinedBank account (account-service''s identifier).';
COMMENT ON COLUMN outgoing_payment.creditor_ledger_account_id IS 'Its ledger account, which the capture credits.';
COMMENT ON COLUMN outgoing_payment.amount_minor IS 'Amount in minor units of currency_code; positive.';
COMMENT ON COLUMN outgoing_payment.currency_code IS 'ISO 4217 code; the debtor''s and the payee''s accounts have it.';
COMMENT ON COLUMN outgoing_payment.rail_code IS 'The rail the customer chose.';
COMMENT ON COLUMN outgoing_payment.remittance_information IS 'What the payment is for, shown to the payee (Max140Text).';
COMMENT ON COLUMN outgoing_payment.end_to_end_id IS 'ISO 20022 end-to-end identification (Max35Text).';
COMMENT ON COLUMN outgoing_payment.hold_id IS 'The ledger hold that reserves the funds.';
COMMENT ON COLUMN outgoing_payment.created_at IS 'When it was ordered.';
COMMENT ON INDEX outgoing_payment_customer IS 'Finds a customer''s payments.';
COMMENT ON INDEX outgoing_payment_rail IS 'Supports the foreign key to payment_rail.';

COMMENT ON TABLE payment_status_change IS 'Every status a payment went through; the latest is its status.';
COMMENT ON COLUMN payment_status_change.payment_id IS 'The payment.';
COMMENT ON COLUMN payment_status_change.change_no IS 'Order of the change, from 1; unique, so concurrent changes after the same one cannot both happen.';
COMMENT ON COLUMN payment_status_change.status IS 'The status reached (the front-end''s PaymentStatus).';
COMMENT ON COLUMN payment_status_change.reason IS 'Why, for REJECTED and CANCELLED: text the customer reads.';
COMMENT ON COLUMN payment_status_change.changed_at IS 'When.';

COMMENT ON TABLE payment_authorisation IS 'The one-time code a payment waits for, bound to its amount and payee.';
COMMENT ON COLUMN payment_authorisation.payment_id IS 'The payment.';
COMMENT ON COLUMN payment_authorisation.code_digest IS 'HMAC-SHA-256 of the payment, amount, currency, payee and code; never the code itself.';
COMMENT ON COLUMN payment_authorisation.expires_at IS 'When the code stops being accepted.';
COMMENT ON COLUMN payment_authorisation.max_attempts IS 'Wrong codes allowed before the payment is cancelled.';

COMMENT ON TABLE payment_authorisation_attempt IS 'Every code a customer entered for a payment, right or wrong.';
COMMENT ON COLUMN payment_authorisation_attempt.payment_id IS 'The payment.';
COMMENT ON COLUMN payment_authorisation_attempt.attempt_no IS 'Order of the attempt, from 1.';
COMMENT ON COLUMN payment_authorisation_attempt.succeeded IS 'Whether the code was right.';
COMMENT ON COLUMN payment_authorisation_attempt.attempted_at IS 'When.';

-- Orders, statuses and attempts are kept and read; nothing changes them.
GRANT SELECT ON payment_rail TO payment_app;
GRANT SELECT, INSERT ON outgoing_payment, payment_status_change, payment_authorisation,
payment_authorisation_attempt TO payment_app;
